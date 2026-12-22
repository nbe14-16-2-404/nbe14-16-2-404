package com.back.domain.play.http;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 스크립트의 http.fetch 를 실제로 보내는 관문. 게임은 이곳을 통해서만 밖으로 나갈 수 있다.
 * (데모의 HttpGateway를 옮기고 DNS 검사를 보강함)
 *
 * <ul>
 *   <li>HTTPS 만, 게임 설정에 등록한 도메인만 (로블록스 HttpService 를 켜는 것과 같은 개념)</li>
 *   <li>도메인이 내부망 IP 로 풀리면 차단 (SSRF 방지: 게임 스크립트가 우리 서버 내부를 찌르지 못하게).
 *       검사한 IP 로 그대로 연결하므로, 검사 뒤에 DNS 답을 바꾸는 방법(DNS 리바인딩)도 통하지 않는다</li>
 *   <li>리다이렉트를 따라가지 않음, 요청당 5초(DNS 조회 시간은 빼고), 응답 1MB, 게임당 분당 120회</li>
 *   <li>비밀키는 {{secret:NAME}} 자리표시자를 요청 직전에 실제 값으로 바꾸고, 응답에 그대로 나오면 다시 가린다</li>
 * </ul>
 */
@Component
public class HttpGateway {

    static final int TIMEOUT_SECONDS = 5;
    static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    static final int MAX_REQUESTS_PER_MINUTE = 120;
    static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final Pattern SECRET = Pattern.compile("\\{\\{secret:([A-Z][A-Z0-9_]{0,39})}}");
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+"); // RFC 9110 token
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
    private final ScheduledExecutorService timeouts = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "http-gateway-timeout");
        t.setDaemon(true);
        return t;
    });
    private final CloseableHttpClient http;
    private final Map<Long, Deque<Long>> recentByGame = new ConcurrentHashMap<>();

    /** 도메인 → IP 조회. 테스트에서 바꿔 끼운다 */
    interface Lookup {
        InetAddress[] find(String host) throws UnknownHostException;
    }

    @Autowired
    public HttpGateway(ObjectMapper json) {
        this(json, InetAddress::getAllByName, HttpGateway::isPublic);
    }

    /** @param allowed 연결해도 되는 IP. 테스트에서 로컬 서버에 연결할 때만 바꾼다 */
    HttpGateway(ObjectMapper json, Lookup lookup, Predicate<InetAddress> allowed) {
        this.json = json;
        Timeout timeout = Timeout.ofSeconds(TIMEOUT_SECONDS);
        this.http = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(new PublicOnlyResolver(lookup, allowed))
                        .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(timeout).setSocketTimeout(timeout).build())
                        // 넘치면 빈 연결이 날 때까지 기다리다 5초 제한에 걸린다. 여러 게임이 같은 API(사전 등)를 쓰므로 한 도메인에 넉넉히 준다
                        .setMaxConnPerRoute(100)
                        .setMaxConnTotal(200)
                        .build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableAuthCaching()
                .disableContentCompression()
                .build();
    }

    /**
     * HTTP 클라이언트가 연결할 때 쓰는 DNS 조회. 여기서 돌려준 IP 로만 연결하므로 "검사한 주소 = 연결한 주소"가 된다.
     * 내부망 주소가 하나라도 섞여 있으면 거절한다.
     */
    private record PublicOnlyResolver(Lookup lookup, Predicate<InetAddress> allowed) implements DnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses;
            try {
                addresses = lookup.find(host);
            } catch (UnknownHostException e) {
                throw new UnknownHostException("도메인을 찾을 수 없습니다: " + host);
            }
            for (InetAddress a : addresses) {
                if (!allowed.test(a)) throw new UnknownHostException("내부망 주소로 연결되는 도메인은 호출할 수 없습니다: " + host);
            }
            return addresses;
        }

        @Override
        public String resolveCanonicalHostname(String host) {
            return host;
        }
    }

    @PreDestroy
    void close() throws IOException {
        executor.shutdownNow();
        timeouts.shutdownNow();
        http.close();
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

        URI uri = withQuery(base, opts.path("query"), grant);
        HttpUriRequestBase req = new HttpUriRequestBase(method, uri);
        JsonNode headers = opts.path("headers");
        for (Map.Entry<String, JsonNode> h : headers.properties()) {
            String name = headerName(h.getKey().trim());
            String lower = name.toLowerCase(Locale.ROOT);
            if (BLOCKED_HEADERS.contains(lower) || lower.startsWith("sec-")) throw new GatewayException("설정할 수 없는 헤더입니다: " + name);
            req.setHeader(name, headerValue(substitute(h.getValue().asString(""), grant)));
        }
        JsonNode body = opts.get("body");
        if (body != null && !body.isNull()) {
            String text = body.isString() ? body.asString() : json.writeValueAsString(body);
            req.setEntity(new ByteArrayEntity(substitute(text, grant).getBytes(StandardCharsets.UTF_8), null));
            if (!body.isString() && headers.path("Content-Type").isMissingNode() && headers.path("content-type").isMissingNode()) {
                req.setHeader("Content-Type", "application/json");
            }
        }

        return send(req, grant);
    }

    String send(HttpUriRequestBase req, Grant grant) throws GatewayException, IOException {
        // 응답을 조금씩 흘려보내며 붙잡아 두는 서버도 있으므로, 연결부터 본문까지 전체 시간을 제한한다
        ScheduledFuture<?> timer = timeouts.schedule(req::cancel, TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            return http.execute(req, res -> {
                byte[] bytes = readBody(res.getEntity());
                if (bytes.length > MAX_RESPONSE_BYTES) throw new TooLargeException(); // 던지면 남은 본문을 받지 않고 연결을 닫는다
                Header type = res.getFirstHeader("content-type");
                return toJson(res.getCode(), type == null ? "" : type.getValue(), bytes, grant);
            });
        } catch (TooLargeException e) {
            throw new GatewayException("응답이 너무 큽니다 (최대 1MB)");
        } catch (UnknownHostException e) {
            throw new GatewayException(e.getMessage());
        } catch (IOException e) {
            if (timer.isDone() || e instanceof SocketTimeoutException) throw new GatewayException("외부 요청이 " + TIMEOUT_SECONDS + "초 안에 끝나지 않았습니다");
            throw e;
        } finally {
            timer.cancel(false);
        }
    }

    private static final class TooLargeException extends IOException {
    }

    private static byte[] readBody(HttpEntity entity) throws IOException {
        if (entity == null) return new byte[0];
        InputStream in = entity.getContent();
        return in == null ? new byte[0] : in.readNBytes(MAX_RESPONSE_BYTES + 1);
    }

    /** "Host: evil" 처럼 이름에 콜론을 넣으면 막아 둔 헤더를 보낼 수 있다. Apache HttpClient 는 이름을 검사하지 않는다 */
    static String headerName(String name) throws GatewayException {
        if (!HEADER_NAME.matcher(name).matches()) throw new GatewayException("잘못된 헤더 이름입니다: " + name);
        return name;
    }

    /** 줄바꿈이 섞이면 헤더를 하나 더 끼워 넣을 수 있으므로 막는다 */
    static String headerValue(String value) throws GatewayException {
        if (value.chars().anyMatch(c -> c < 0x20 && c != '\t' || c == 0x7f)) throw new GatewayException("헤더 값에 줄바꿈 같은 제어 문자를 쓸 수 없습니다");
        return value;
    }

    private String toJson(int status, String contentType, byte[] bytes, Grant grant) {
        ObjectNode out = json.createObjectNode();
        out.put("status", status);
        out.putObject("headers").put("content-type", contentType);
        out.put("text", redact(new String(bytes, charsetOf(contentType)), grant));
        return json.writeValueAsString(out);
    }

    static URI parseUrl(String url) throws GatewayException {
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

    /** 공인 IP 인지 확인 (루프백, 사설망, 링크로컬, CGNAT, 멀티캐스트 등은 false) */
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
        if (a instanceof Inet6Address) {
            if ((b[0] & 0xe0) != 0x20) return false; // 공인 대역은 2000::/3 뿐 (ULA, NAT64 등 제외)
            if (b[0] == 0x20 && b[1] == 0x02) return false; // 6to4: 안에 사설 IPv4 를 담을 수 있다
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0) return false; // Teredo: 위와 같은 이유
        }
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
