package com.back.domain.play.script;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.ResourceLimits;
import org.graalvm.polyglot.SandboxPolicy;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.SourceSection;
import org.graalvm.polyglot.Value;
import org.springframework.core.io.ClassPathResource;

import com.back.domain.play.game.place.ScriptModule;

/**
 * 회원이 에디터에서 쓴 서버 스크립트를 GraalJS 샌드박스에서 실행한다. 방(Room) 하나당 하나.
 *
 * <p>실행 순서
 * <ol>
 *   <li>runtime.js 를 실행해 workspace, players, after, datastore ... 같은 API 를 전역에 만든다.</li>
 *   <li>모듈을 등록한다. 실행은 스크립트가 require 로 처음 부를 때 한다.</li>
 *   <li>회원 스크립트(server.js)를 실행한다. 보통 여기서 이벤트 핸들러를 등록한다 (players.onJoin, part.onTouched).</li>
 *   <li>이후 게임 중에 일이 생기면(입장, 닿음, 타이머) Room 이 {@link #dispatch} 로 알려준다.</li>
 * </ol>
 *
 * <p>막는 것
 * <ul>
 *   <li>Java 클래스, 파일, 네트워크, 스레드 접근: SandboxPolicy.CONSTRAINED 로 차단. 플랫폼 기능은 HostApi 로만.</li>
 *   <li>무한 루프: 호출마다 실행 문장 수 제한(statement limit). 넘으면 스크립트를 멈춘다 (방은 계속 돈다).
 *       문장 수에 안 잡히는 오래 도는 내장 함수는 {@link ScriptMemoryGuard} 가 CPU 시간으로 멈춘다.</li>
 *   <li>메모리 독차지: {@link ScriptMemoryGuard} 가 지켜보다가 많이 쓰는 스크립트를 멈춘다.</li>
 * </ul>
 *
 * <p>GraalJS Context 는 스레드 안전하지 않으므로 항상 방의 루프 스레드에서만 호출해야 한다.
 */
public final class ServerScript implements AutoCloseable {

    static final long STATEMENT_LIMIT = 1_000_000;

    private static final String OUT_OF_MEMORY = "스크립트가 메모리를 너무 많이 써서 멈췄습니다. 큰 배열이나 문자열, 계속 쌓이는 데이터가 있는지 확인하세요.";
    private static final String TOO_LONG = "스크립트가 너무 오래 실행되어 멈췄습니다 (무한 루프?). 스크립트를 고친 뒤 다시 시작하세요.";
    private static final String CLOSED = "스크립트가 예기치 않게 멈췄습니다.";
    /** 스크립트가 완전히 멈췄을 때 남기는 오류. 코드 위치가 붙지 않는다 */
    public static final Set<String> STOP_REASONS = Set.of(OUT_OF_MEMORY, TOO_LONG, CLOSED);

    /** 문법 검사에만 쓴다. 회원 코드를 실행하지 않으므로 함께 써도 된다 */
    private static final Engine SYNTAX_ENGINE = newEngine();

    private static final String RUNTIME_NAME = "runtime.js";
    private static final Source RUNTIME = loadRuntime();
    private static final String SERVER_NAME = "server.js";
    /** 플랫폼 API 이름을 모두 선언하는 코드. 이름이 겹치는지 검사할 때 쓴다 */
    private static final String DECLARE_API_NAMES = declareApiNames();
    /** 문법 오류 메시지 앞에 붙는 "shop.js:1:22 " */
    private static final Pattern SYNTAX_ERROR_POSITION = Pattern.compile("^SyntaxError: \\S+\\.js:\\d+:\\d+ ");

    private final Engine engine;
    private final Context context;
    private final HostApi.Target target;
    final ScriptMemoryGuard.Usage memory; // 테스트에서도 쓴다
    private volatile Value dispatcher; // 닫히면 null
    private volatile boolean dead; // RoomManager 가 다른 스레드에서 읽는다

    /**
     * @param partsJson 맵의 블록 목록(JSON 배열). 스크립트 쪽 workspace 가 이걸로 시작한다
     */
    public ServerScript(String code, List<ScriptModule> modules, String partsJson, HostApi.Target target) {
        this.target = target;
        // 엔진을 스크립트끼리 함께 쓰면 안 된다. 하나가 Object.prototype[7] = 1 을 실행하면 다른 게임의 배열까지
        // 느린 방식으로 바뀌어 메모리를 약 18배 쓴다. 따로 두면 방마다 약 1MB가 더 든다.
        this.engine = newEngine();
        this.context = Context.newBuilder("js")
                .engine(engine)
                .sandbox(SandboxPolicy.CONSTRAINED)
                .resourceLimits(ResourceLimits.newBuilder().statementLimit(STATEMENT_LIMIT, null).build())
                .build();
        this.memory = ScriptMemoryGuard.register(this::closeContext);
        guard("스크립트 시작", () -> {
            Value runtime = context.eval(RUNTIME).execute(new HostApi(target), partsJson);
            dispatcher = runtime.getMember("dispatch");
            // 모듈 코드는 runtime.js 가 위험한 기능을 없앤 뒤에만 읽는다. 먼저 읽으면 그 기능을 챙겨 둘 수 있다
            Value defineModule = runtime.getMember("defineModule");
            for (ScriptModule module : modules) defineModule.execute(module.name(), context.eval(toSource(module)));
            context.eval(toSource(code));
        });
    }

    /** 게임 이벤트를 스크립트에 전달한다. type: join, leave, touch, touchEnded, timer */
    public void dispatch(String type, String json) {
        if (dead) return;
        guard("이벤트(" + type + ") 처리", () -> {
            Value d = dispatcher;
            if (d == null) throw new IllegalStateException("이미 닫힌 스크립트");
            d.execute(type, json);
        });
    }

    public boolean isDead() {
        return dead;
    }

    private void guard(String what, Runnable r) {
        if (dead) return;
        memory.begin();
        try {
            context.resetLimits();
            r.run();
        } catch (PolyglotException | IllegalStateException e) {
            // 메모리나 시간 때문에 이벤트 사이에 닫혔으면 다음 이벤트에서 여기로 온다
            boolean outOfMemory = memory.isMemoryExceeded()
                    || e instanceof PolyglotException p && p.isResourceExhausted() && !p.isCancelled();
            if (outOfMemory) {
                die(OUT_OF_MEMORY);
            } else if (e instanceof PolyglotException p && !p.isResourceExhausted() && !p.isCancelled()) {
                target.log("error", what + " 중 오류: " + describe(p));
                // 시작 중 오류면 핸들러가 반쯤만 등록됐을 수 있지만, 데모에서는 등록된 것까지는 그대로 돌린다
            } else if (e instanceof IllegalStateException && !memory.isTimeExceeded()) {
                die(CLOSED); // 다른 이유로 이미 닫혀 있었음
            } else {
                die(TOO_LONG);
            }
        } finally {
            memory.end();
        }
    }

    /** 방이 닫힐 때까지 기다리지 않고 바로 닫아, 스크립트가 쌓아 둔 메모리를 돌려받는다. */
    private void die(String reason) {
        dead = true;
        close();
        target.log("error", reason);
    }

    private static String describe(PolyglotException e) {
        String msg = String.valueOf(e.getMessage());
        SourceSection loc = e.getSourceLocation();
        if (!isUserCode(loc)) {
            // 플랫폼 함수 안에서 난 오류면, 그 함수를 부른 회원 코드의 위치를 알려 준다
            loc = StreamSupport.stream(e.getPolyglotStackTrace().spliterator(), false)
                    .map(PolyglotException.StackFrame::getSourceLocation)
                    .filter(ServerScript::isUserCode)
                    .findFirst().orElse(null);
        }
        if (loc == null) return msg;

        int line = loc.getStartLine();
        Matcher syntaxError = SYNTAX_ERROR_POSITION.matcher(msg);
        if (syntaxError.find()) {
            // 뒤따르는 코드 조각에는 모듈을 감싼 코드가 섞여 있어 첫 줄만 쓴다
            msg = "SyntaxError: " + msg.substring(syntaxError.end()).lines().findFirst().orElse("");
            Source source = loc.getSource();
            if (!SERVER_NAME.equals(source.getName()) && line == source.getLineCount()) {
                // 모듈을 감싼 마지막 줄까지 가서야 난 오류
                msg = "SyntaxError: 괄호나 따옴표를 닫지 않았거나 짝이 맞지 않습니다";
                line--;
            }
        }
        return msg + " (" + loc.getSource().getName() + ":" + line + ")";
    }

    private static boolean isUserCode(SourceSection loc) {
        return loc != null && loc.getSource().getName().endsWith(".js") && !RUNTIME_NAME.equals(loc.getSource().getName());
    }

    private static Source toSource(String code) {
        return Source.newBuilder("js", code, SERVER_NAME).buildLiteral();
    }

    /** 모듈마다 변수가 따로 놀고 return 으로 값을 돌려줄 수 있게 함수로 감싼다. 줄 번호가 밀리지 않게 첫 줄에 붙인다 */
    private static Source toSource(ScriptModule module) {
        return Source.newBuilder("js", "(function () {" + module.code() + "\n})", module.name() + ".js").buildLiteral();
    }

    /** 저장·발행할 때 실행하지 않고 문법만 검사한다. @return 처음 찾은 오류 메시지, 없으면 null */
    public static String checkSyntax(String code, List<ScriptModule> modules) {
        try (Context c = Context.newBuilder("js").engine(SYNTAX_ENGINE).sandbox(SandboxPolicy.CONSTRAINED).build()) {
            c.parse(toSource(code));
            for (ScriptModule module : modules) c.parse(toSource(module));
            return checkNames(c, code);
        } catch (PolyglotException e) {
            return describe(e);
        }
    }

    /**
     * server.js 가 플랫폼 API 와 같은 이름을 맨 바깥에 선언했는지 본다. 문법은 맞지만, 게임을 시작할 때 오류가 나거나(const, let, function, class)
     * 넣은 값이 무시된다(var).
     *
     * <p>JS 는 선언을 모두 확인한 다음 첫 줄부터 실행한다. 그래서 첫 줄에 throw 를 넣으면 회원 코드는 실행하지 않고 선언만 확인할 수 있다.
     * API 를 만드는 대신 이름만 let 으로 선언해 둔다. API 가 있으면 var 는 겹쳐도 오류가 나지 않는다.
     */
    private static String checkNames(Context c, String code) {
        c.eval("js", DECLARE_API_NAMES);
        try {
            c.eval(toSource("throw null;" + code));
            return null;
        } catch (PolyglotException e) {
            Value thrown = e.getGuestObject();
            if (thrown != null && thrown.isNull()) return null; // 위에서 넣은 throw
            // 이 오류는 위치가 늘 1줄로 나와서 줄 번호를 적지 않는다
            return "플랫폼이 쓰는 이름은 변수나 함수 이름으로 쓸 수 없습니다. " + e.getMessage() + " (server.js)";
        }
    }

    private static String declareApiNames() {
        try (Context c = Context.newBuilder("js").engine(SYNTAX_ENGINE).sandbox(SandboxPolicy.CONSTRAINED).build()) {
            return "let " + c.eval(RUNTIME).execute(new HostApi(null), "[]").getMember("apiNames").asString() + ";";
        }
    }

    @Override
    public void close() {
        memory.unregister();
        closeContext();
    }

    private void closeContext() {
        try {
            context.close(true);
            engine.close();
        } catch (RuntimeException ignored) {
            // 이미 닫힌 경우
        } finally {
            dispatcher = null; // 들고 있으면 스크립트가 쌓아 둔 메모리를 돌려받지 못한다
        }
    }

    private static Engine newEngine() {
        return Engine.newBuilder("js")
                .sandbox(SandboxPolicy.CONSTRAINED)
                .out(OutputStream.nullOutputStream())
                .err(OutputStream.nullOutputStream())
                .option("engine.WarnInterpreterOnly", "false")
                .build();
    }

    private static Source loadRuntime() {
        try (InputStream in = new ClassPathResource("play/script/runtime.js").getInputStream()) {
            return Source.newBuilder("js", new String(in.readAllBytes(), StandardCharsets.UTF_8), RUNTIME_NAME).buildLiteral();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
