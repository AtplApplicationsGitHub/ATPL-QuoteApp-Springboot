package com.officekind.quotes.platform;

import com.adventsys.platform.exception.ResourceNotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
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

import java.util.ArrayList;
import java.util.Optional;
import java.util.List;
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

    private static final int USER_PAGE_SIZE = 100;
    /** A tenant with more users than this does not address its approvals by listing everyone. */
    private static final int MAX_USER_PAGES = 20;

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
            ResponseEntity<String> response = restTemplate.exchange(
                    platformBaseUrl + "/api/v1/platform/parties/" + partyId,
                    HttpMethod.GET,
                    new HttpEntity<>(forwardedHeaders()),
                    String.class);
            String body = response.getBody();
            if (body == null || body.isBlank()) {
                throw new ResourceNotFoundException("Customer", partyId);
            }
            return objectMapper.treeToValue(unwrap(body), PlatformParty.class);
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
     * One tenant user, for addressing them by name and email. Empty rather than throwing when the
     * platform refuses or does not know them — a notification is never a reason to fail the action
     * that triggered it.
     */
    public Optional<PlatformUser> getUser(UUID userId) {
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    platformBaseUrl + "/api/v1/core/users/" + userId,
                    HttpMethod.GET,
                    new HttpEntity<>(forwardedHeaders()),
                    String.class);
            String body = response.getBody();
            if (body == null || body.isBlank()) {
                return Optional.empty();
            }
            return Optional.ofNullable(objectMapper.treeToValue(unwrap(body), PlatformUser.class));
        } catch (Exception e) {
            log.warn("Could not read user {} to notify them: {}", userId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The tenant's users holding a given platform role.
     *
     * <p>The platform's user list has no role filter, so this pages through and filters here. It
     * also requires the {@code users.view} authority, and the token being forwarded is the
     * caller's — a salesperson submitting a quote will usually not have it. That case returns
     * empty rather than throwing: a quote must still submit when the notification cannot be
     * addressed. The caller logs it.
     *
     * <p>Making this work for everyone needs a service credential, the way crm-api does it with
     * {@code platform.service-auth.*}. That credential does not exist for this service yet.
     */
    public List<PlatformUser> usersWithRole(String role) {
        List<PlatformUser> matches = new ArrayList<>();
        int page = 0;
        try {
            while (page < MAX_USER_PAGES) {
                ResponseEntity<String> response = restTemplate.exchange(
                        platformBaseUrl + "/api/v1/core/users?page=" + page + "&size=" + USER_PAGE_SIZE,
                        HttpMethod.GET,
                        new HttpEntity<>(forwardedHeaders()),
                        String.class);
                String body = response.getBody();
                if (body == null || body.isBlank()) {
                    break;
                }
                JsonNode data = unwrap(body);
                JsonNode content = data.has("content") ? data.get("content") : data;
                if (!content.isArray() || content.isEmpty()) {
                    break;
                }
                for (JsonNode node : content) {
                    PlatformUser user = objectMapper.treeToValue(node, PlatformUser.class);
                    if (role.equalsIgnoreCase(user.getRole())) {
                        matches.add(user);
                    }
                }
                if (content.size() < USER_PAGE_SIZE) {
                    break;
                }
                page++;
            }
        } catch (HttpClientErrorException.Forbidden | HttpClientErrorException.Unauthorized e) {
            log.warn("Could not read tenant users to find {} approvers: the caller's token lacks "
                    + "users.view. A service credential is needed for this.", role);
            return List.of();
        } catch (Exception e) {
            log.warn("Could not read tenant users to find {} approvers: {}", role, e.getMessage());
            return List.of();
        }
        return matches;
    }

    /**
     * The payload inside platform-service's {@code ApiResponse} envelope, or the whole body if it
     * is not wrapped.
     *
     * <p>Read as a string and parsed here rather than handed to RestTemplate as a typed response.
     * Two Jackson majors are on the classpath — Boot 4's own Jackson 3 and the Jackson 2 that
     * jjwt brings — so which one a message converter would reach for is not something this client
     * should have an opinion about. crm-api's platform client does the same.
     */
    private JsonNode unwrap(String body) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(body);
        return root.has("data") ? root.get("data") : root;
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
