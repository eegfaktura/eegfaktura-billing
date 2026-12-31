package org.vfeeg.eegfaktura.billing.config;

import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.vfeeg.eegfaktura.billing.rest.TestTokens;
import org.vfeeg.eegfaktura.billing.support.PostgresContainerHolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * Real HTTP requests against the started service, with the token of an EEG admin of RC100100.
 */
abstract class SpringdocAccessTestBase {

    @DynamicPropertySource
    static void postgresqlProperties(DynamicPropertyRegistry registry) {
        PostgresContainerHolder.register(registry);
        TestTokens.registerIssuer(registry);
    }

    @LocalServerPort
    int port;

    HttpResponse<String> getWithToken(final String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", TestTokens.bearer(TestTokens.token(List.of("RC100100"), List.of(TestTokens.ADMIN_GROUP))))
                .header("Tenant", "RC100100")
                .GET().build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
