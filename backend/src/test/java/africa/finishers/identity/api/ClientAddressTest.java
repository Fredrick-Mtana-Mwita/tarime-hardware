package africa.finishers.identity.api;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientAddressTest {
    static MockHttpServletRequest request(String... headers){
        var request=new MockHttpServletRequest();request.setRemoteAddr("10.0.0.9");
        for(String header:headers)request.addHeader("X-Forwarded-For",header);return request;
    }
    @Test void theHeaderIsIgnoredUnlessProxiesAreTrusted() {
        assertThat(new ClientAddress(0,false).of(request("203.0.113.5"))).isEqualTo("10.0.0.9");
    }
    @Test void anInventedLeftmostAddressIsNeverUsed() {
        var two=new ClientAddress(2,true);
        assertThat(two.of(request("1.1.1.1, 203.0.113.5, 172.16.0.1"))).isEqualTo("203.0.113.5");
        assertThat(two.of(request("9.9.9.9, 8.8.8.8, 203.0.113.5 ,172.16.0.1"))).isEqualTo("203.0.113.5");
        assertThat(two.of(request("9.9.9.9","203.0.113.5","172.16.0.1"))).isEqualTo("203.0.113.5");
    }
    @Test void aShorterChainThanExpectedFallsBackToTheConnection() {
        assertThat(new ClientAddress(2,false).of(request("203.0.113.5"))).isEqualTo("10.0.0.9");
        assertThat(new ClientAddress(1,false).of(request())).isEqualTo("10.0.0.9");
        assertThat(new ClientAddress(1,false).of(request(" , "))).isEqualTo("10.0.0.9");
    }
    @Test void anImpossibleProxyCountStopsTheServerFromStarting() {
        assertThatThrownBy(()->new ClientAddress(-1,false)).isInstanceOf(IllegalArgumentException.class);
    }
}
