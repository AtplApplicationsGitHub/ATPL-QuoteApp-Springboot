package com.officekind.quotes.platform;

import com.adventsys.platform.exception.ResourceNotFoundException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Reads the platform party master, forwarding the caller's own token.
 *
 * <p>Forwarding rather than holding a service credential is deliberate: a user who cannot see a
 * party in CRM cannot see it through a quote either, and this service never has more authority
 * than whoever is asking. Same shape as crm-api's client, including unwrapping the
 * {@code ApiResponse} envelope.
 */
@Component
@Slf4j
public class PlatformClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String platformBaseUrl;

    public PlatformClient(RestTemplate restTemplate,
                          ObjectMapper objectMapper,
                          @Value("${platform.service.url:http://localhost:8090}") String platformBaseUrl) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.platformBaseUrl = platformBaseUrl;
    }

    /** The party, or a not-found if this tenant cannot see it. */
    public PlatformParty getParty(UUID partyId) {
        try {
            ResponseEntity<JsonNode> response = restTemplate.exchange(
                    platformBaseUrl + "/api/v1/platform/parties/" + partyId,
                    HttpMethod.GET,
                    new HttpEntity<>(forwardedHeaders()),
                    JsonNode.class);
            JsonNode body = response.getBody();
            if (body == null) {
                throw new ResourceNotFoundException("Customer", partyId);
            }
            JsonNode data = body.has("data") ? body.get("data") : body;
            return objectMapper.treeToValue(data, PlatformParty.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResourceNotFoundException("Customer", partyId);
        } catch (HttpClientErrorException e) {
            log.warn("Platform refused the party read for {}: {}", partyId, e.getStatusCode());
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the customer from platform-service", e);
        }
    }

    /**
     * The caller's Authorization and tenant headers, passed straight through. There is no fallback
     * when they are absent: a call with no caller is a bug, not a request to act as nobody.
     */
    private HttpHeaders forwardedHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            throw new IllegalStateException("No request in scope; the platform call has no token to forward");
        }
        HttpServletRequest request = attrs.getRequest();
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        String tenantId = request.getHeader("X-Tenant-ID");
        if (auth != null) {
            headers.set(HttpHeaders.AUTHORIZATION, auth);
        }
        if (tenantId != null) {
            headers.set("X-Tenant-ID", tenantId);
        }
        return headers;
    }
}
