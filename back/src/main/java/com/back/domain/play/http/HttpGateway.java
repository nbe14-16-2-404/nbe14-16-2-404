package com.back.domain.play.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 스크립트의 http.fetch 를 실제로 보내는 관문. 게임은 이곳을 통해서만 밖으로 나갈 수 있다.
 * (데모의 HttpGateway를 그대로 옮김)
 *
 * <ul>
 *   <li>HTTPS 만, 게임 설정에 등록한 도메인만 (로블록스 HttpService 를 켜는 것과 같은 개념)</li>
 *   <li>도메인이 내부망 IP 로 풀리면 차단 (SSRF 방지: 게임 스크립트가 우리 서버 내부를 찌르지 못하게)</li>
 *   <li>리다이렉트를 따라가지 않음, 요청당 5초, 응답 1MB, 게임당 분당 120회</li>
 *   <li>비밀키는 {{secret:NAME}} 자리표시자를 요청 직전에 실제 값으로 바꾸고, 응답에 그대로 나오면 다시 가린다</li>
 * </ul>
 *
 * TODO(기획서 4-2 보강 1): IP 검사와 실제 연결이 DNS를 따로 조회한다. 검사한 IP로 그대로 연결하도록 고정해야 한다.
 */
@Component
public class HttpGateway {

    static final Duration TIMEOUT = Duration.ofSeconds(5);
    static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    static final int MAX_REQUESTS_PER_MINUTE = 120;
    static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final Pattern SECRET = Pattern.compile("\\{\\{secret:([A-Z][A-Z0-9_]{0,39})}}");
    private static final Set<String> BLOCKED_HEADERS = Set.of(
            "host", "cookie", "connection", "content-length", "transfer-encoding", "upgrade", "expect",
            "te", "trailer", "keep-alive", "proxy-authorization", "proxy-connection", "forwarded", "x-forwarded-for");

    /** 게임 하나가 쓸 수 있는 범위 */
    public record Grant(long gameId, List<String> allowedHosts, Map<String, String> secrets) {
    }

    /** error 가 있으면 실패, 아니면 responseJson = {"status", "headers", "text"} */
    public record Result(String error, String responseJson) {
    }

    public static class GatewayException extends Exception {
        public GatewayException(String message) {
            super(message);
        }
    }

    private final ObjectMapper json;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT)
            .executor(executor)
            .build();
    private final Map<Long, Deque<Long>> recentByGame = new ConcurrentHashMap<>();

    public HttpGateway(ObjectMapper json) {
        this.json = json;
    }

    public static String placeholder(String name) {
        return "{{secret:" + name + "}}";
    }

    /** 다른 스레드에서 요청하고 결과를 done 으로 넘긴다. done 은 방 루프로 다시 넘겨야 한다. 예외는 던지지 않는다. */
    public void fetch(Grant grant, String url, String optionsJson, Consumer<Result> done) {
        executor.execute(() -> {
            Result result;
            try {
                result = new Result(null, perform(grant, url, optionsJson));
            } catch (GatewayException e) {
                result = new Result(e.getMessage(), null);
            } catch (IOException e) {
                result = new Result("외부 요청 실패: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage()), null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result = new Result("외부 요청이 중단되었습니다", null);
            } catch (RuntimeException e) {
                result = new Result("외부 요청 실패: " + e.getMessage(), null);
            }
            done.accept(result);
        });
    }

    String perform(Grant grant, String rawUrl, String optionsJson) throws GatewayException, IOException, InterruptedException {
        checkRate(grant.gameId());
        JsonNode opts = json.readTree(optionsJson == null || optionsJson.isBlank() ? "{}" : optionsJson);
        String method = opts.path("method").asString("GET").toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) throw new GatewayException("지원하지 않는 메서드입니다: " + method);

        // URL 에 비밀키를 넣으면 도메인 판정 전에 값이 섞이므로 금지 (query, headers, body 로만)
        if (rawUrl != null && rawUrl.contains("{{secret:")) {
            throw new GatewayException("비밀키는 URL 에 넣을 수 없습니다. options 의 query, headers, body 로 넘기세요");
        }
        URI base = parseUrl(rawUrl);
        String host = base.getHost().toLowerCase(Locale.ROOT);
        if (!grant.allowedHosts().contains(host)) {
            throw new GatewayException("허용되지 않은 도메인입니다: " + host + " (에디터의 게임 설정 → 허용 도메인에 추가하세요)");
        }
        rejectNonPublicAddress(host);

        URI uri = withQuery(base, opts.path("query"), grant);
        HttpRequest.Builder req = HttpRequest.newBuilder(uri).timeout(TIMEOUT);
        JsonNode headers = opts.path("headers");
        for (Map.Entry<String, JsonNode> h : headers.properties()) {
            String name = h.getKey().trim();
            String lower = name.toLowerCase(Locale.ROOT);
            if (BLOCKED_HEADERS.contains(lower) || lower.startsWith("sec-")) throw new GatewayException("설정할 수 없는 헤더입니다: " + name);
            req.header(name, substitute(h.getValue().asString(""), grant));
        }
        JsonNode body = opts.get("body");
        HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.noBody();
        if (body != null && !body.isNull()) {
            String text = body.isString() ? body.asString() : json.writeValueAsString(body);
            publisher = HttpRequest.BodyPublishers.ofString(substitute(text, grant));
            if (!body.isString() && headers.path("Content-Type").isMissingNode() && headers.path("content-type").isMissingNode()) {
                req.header("Content-Type", "application/json");
            }
        }
        req.method(method, publisher);

        HttpResponse<InputStream> res = http.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
        byte[] bytes;
        try (InputStream in = res.body()) {
            bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
        }
        if (bytes.length > MAX_RESPONSE_BYTES) throw new GatewayException("응답이 너무 큽니다 (최대 1MB)");
        String contentType = res.headers().firstValue("content-type").orElse("");

        ObjectNode out = json.createObjectNode();
        out.put("status", res.statusCode());
        out.putObject("headers").put("content-type", contentType);
        out.put("text", redact(new String(bytes, charsetOf(contentType)), grant));
        return json.writeValueAsString(out);
    }

    private static URI parseUrl(String url) throws GatewayException {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException | NullPointerException e) {
            throw new GatewayException("잘못된 URL 입니다: " + url);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new GatewayException("https 주소만 호출할 수 있습니다");
        if (uri.getHost() == null || uri.getRawUserInfo() != null) throw new GatewayException("잘못된 URL 입니다");
        if (uri.getPort() != -1 && uri.getPort() != 443) throw new GatewayException("443 이외의 포트는 사용할 수 없습니다");
        if (uri.getRawFragment() != null) throw new GatewayException("URL 에 # 을 쓸 수 없습니다");
        return uri;
    }

    /** 도메인이 공인 IP 로만 풀리는지 확인 (루프백, 사설망, 링크로컬, CGNAT, 멀티캐스트 차단) */
    static void rejectNonPublicAddress(String host) throws GatewayException {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new GatewayException("도메인을 찾을 수 없습니다: " + host);
        }
        for (InetAddress a : addresses) {
            if (!isPublic(a)) throw new GatewayException("내부망 주소로 연결되는 도메인은 호출할 수 없습니다: " + host);
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xff, second = b[1] & 0xff;
            if (first == 0 || first >= 240) return false;
            if (first == 100 && second >= 64 && second <= 127) return false; // CGNAT
            if (first == 198 && (second == 18 || second == 19)) return false;
        }
        if (a instanceof Inet6Address && (b[0] & 0xfe) == 0xfc) return false; // ULA
        return true;
    }

    private void checkRate(long gameId) throws GatewayException {
        Deque<Long> times = recentByGame.computeIfAbsent(gameId, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
            if (times.size() >= MAX_REQUESTS_PER_MINUTE) {
                throw new GatewayException("외부 요청 한도 초과 (게임당 분당 " + MAX_REQUESTS_PER_MINUTE + "회)");
            }
            times.addLast(now);
        }
    }

    static String substitute(String text, Grant grant) throws GatewayException {
        if (text == null || !text.contains("{{secret:")) return text;
        Matcher m = SECRET.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = grant.secrets().get(m.group(1));
            if (value == null) throw new GatewayException("등록되지 않은 비밀키입니다: " + m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 응답에 비밀키 값이 그대로 들어 있으면(요청 파라미터를 되돌려주는 API) 자리표시자로 가린다 */
    static String redact(String text, Grant grant) {
        String out = text;
        for (Map.Entry<String, String> s : grant.secrets().entrySet()) {
            if (s.getValue().length() < 4) continue;
            out = out.replace(s.getValue(), placeholder(s.getKey()));
            String encoded = URLEncoder.encode(s.getValue(), StandardCharsets.UTF_8);
            if (!encoded.equals(s.getValue())) out = out.replace(encoded, placeholder(s.getKey()));
        }
        return out;
    }

    private static URI withQuery(URI base, JsonNode query, Grant grant) throws GatewayException {
        if (query == null || query.isMissingNode() || query.isNull() || query.isEmpty()) return base;
        if (!query.isObject()) throw new GatewayException("options.query 는 객체여야 합니다");
        StringBuilder q = new StringBuilder(base.getRawQuery() == null ? "" : base.getRawQuery());
        for (Map.Entry<String, JsonNode> e : query.properties()) {
            if (e.getValue().isNull()) continue;
            if (!q.isEmpty()) q.append('&');
            q.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(substitute(e.getValue().asString(), grant), StandardCharsets.UTF_8));
        }
        String s = base.toString();
        int idx = s.indexOf('?');
        return URI.create((idx < 0 ? s : s.substring(0, idx)) + "?" + q);
    }

    private static Charset charsetOf(String contentType) {
        Matcher m = Pattern.compile("charset=([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(contentType);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (RuntimeException ignored) {
                // 알 수 없는 charset
            }
        }
        return StandardCharsets.UTF_8;
    }
}
