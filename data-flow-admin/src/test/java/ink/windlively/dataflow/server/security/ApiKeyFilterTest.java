package ink.windlively.dataflow.server.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyFilterTest {

    private static MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        return request;
    }

    @Test
    void datasourceEndpointsRequireApiKey() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean();

        filter.doFilter(request("/datasources"), response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(invoked).isFalse();
    }

    @Test
    void validKeyPasses() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletRequest request = request("/datasources");
        request.addHeader("X-API-Key", "secret");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(invoked).isTrue();
    }

    @Test
    void exposedEndpointsAreNotProtected() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter("secret");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean();

        filter.doFilter(request("/inflow"), response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(invoked).isTrue();
    }
}
