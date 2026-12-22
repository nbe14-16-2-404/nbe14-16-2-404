package com.back.domain.play.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.back.domain.play.http.HttpGateway.GatewayException;
import com.back.domain.play.http.HttpGateway.Grant;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class HttpGatewayTest {

    private final Grant grant = new Grant(1, List.of("api.example.com"), Map.of("API_KEY", "p@ss/word"));

    @ParameterizedTest
    @ValueSource(strings = {
            "127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.0.1", "169.254.169.254", "0.0.0.0", "100.64.0.1", "198.18.0.1", "224.0.0.1", "255.255.255.255",
            "::1", "::", "fe80::1", "fc00::1", "fd12::1", "ff02::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1", "64:ff9b::7f00:1", "2002:7f00:1::", "2001:0:1::1"})
    void 내부망_주소는_막는다(String ip) throws Exception {
        assertThat(HttpGateway.isPublic(InetAddress.getByName(ip))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "1.1.1.1", "100.63.0.1", "172.32.0.1", "2001:4860:4860::8888", "2606:4700:4700::1111"})
    void 공인_주소는_허용한다(String ip) throws Exception {
        assertThat(HttpGateway.isPublic(InetAddress.getByName(ip))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://api.example.com/", "file:///etc/passwd", "https://user:pw@api.example.com/", "https://api.example.com@evil.com/",
            "https://api.example.com:8443/", "https://api.example.com/#x", "https:///path", "not a url"})
    void 잘못된_주소는_거절한다(String url) {
        assertThatThrownBy(() -> HttpGateway.parseUrl(url)).isInstanceOf(GatewayException.class);
    }

    @Test
    void 정상_주소는_받는다() {
        assertThatCode(() -> HttpGateway.parseUrl("https://api.example.com:443/v1?q=1")).doesNotThrowAnyException();
    }

    @Test
    void 비밀키를_채우고_응답에서는_가린다() throws Exception {
        assertThat(HttpGateway.substitute("Bearer {{secret:API_KEY}}", grant)).isEqualTo("Bearer p@ss/word");
        assertThat(HttpGateway.redact("a=p@ss/word&b=p%40ss%2Fword", grant)).isEqualTo("a={{secret:API_KEY}}&b={{secret:API_KEY}}");
        assertThatThrownBy(() -> HttpGateway.substitute("{{secret:NOPE}}", grant)).isInstanceOf(GatewayException.class);
        assertThatThrownBy(() -> HttpGateway.headerValue("a\r\nHost: evil")).isInstanceOf(GatewayException.class);
    }

    @Test
    void 허용하지_않은_도메인은_DNS도_조회하지_않는다() {
        AtomicInteger lookups = new AtomicInteger();
        HttpGateway gateway = gateway(host -> {
            lookups.incrementAndGet();
            throw new UnknownHostException(host);
        });
        assertThatThrownBy(() -> gateway.perform(grant, "https://evil.com/", "{}")).hasMessageContaining("허용되지 않은 도메인");
        assertThat(lookups).hasValue(0);
    }

    /** 연결에 쓰는 조회가 곧 검사하는 조회라서, 검사 때와 연결 때 다른 IP 를 줄 틈이 없다 */
    @Test
    void 연결할_때_쓰는_DNS_답이_내부망이면_연결하지_않는다() {
        AtomicInteger lookups = new AtomicInteger();
        HttpGateway gateway = gateway(host -> {
            lookups.incrementAndGet();
            return new InetAddress[] {InetAddress.getByName("8.8.8.8"), InetAddress.getByName("127.0.0.1")};
        });
        assertThatThrownBy(() -> gateway.perform(grant, "https://api.example.com/", "{}")).hasMessageContaining("내부망 주소");
        assertThat(lookups).hasValue(1);
    }

    private static HttpGateway gateway(HttpGateway.Lookup lookup) {
        return new HttpGateway(JsonMapper.builder().build(), lookup);
    }
}
