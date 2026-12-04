package com.officekind.quotes.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Sends the approval notifications through Brevo's HTTP API.
 *
 * <p>Never throws. A notification that cannot be delivered is logged and the action that triggered
 * it stands: a quote that has been submitted has been submitted, whether or not an email went out.
 */
@Service
@Slf4j
public class BrevoEmailService {

    @Value("${brevo.api.key}")
    private String apiKey;

    @Value("${brevo.sender.email}")
    private String senderEmail;

    @Value("${brevo.sender.name}")
    private String senderName;

    private final ObjectMapper objectMapper;

    /**
     * Bounded on purpose. The callers are inside {@code @Transactional} methods, so a Brevo that
     * accepts the connection and then says nothing would hold a database transaction open for as
     * long as it felt like.
     */
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public BrevoEmailService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void sendEmail(String toEmail, String toName, String subject, String htmlContent) {
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("No Brevo API key configured; not sending \"{}\" to {}", subject, toEmail);
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .header("accept", "application/json")
                    .header("api-key", apiKey)
                    .header("content-type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(payload(toEmail, toName, subject, htmlContent)))
                    .build();

            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.info("Sent \"{}\" to {}", subject, toEmail);
            } else {
                log.warn("Brevo refused \"{}\" to {}: {} {}",
                        subject, toEmail, response.statusCode(), response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while sending \"{}\" to {}", subject, toEmail);
        } catch (Exception e) {
            log.warn("Could not send \"{}\" to {}: {}", subject, toEmail, e.getMessage());
        }
    }

    /**
     * The request body, built by Jackson rather than by string formatting.
     *
     * <p>It used to be a text block with the five values interpolated in, and only
     * {@code htmlContent} escaped — for double quotes, and not for backslashes. A customer called
     * {@code Smith "Bob" Ltd} therefore produced invalid JSON and an email that silently never
     * arrived, and a single backslash anywhere did the same. Every one of these values comes from
     * a quote, a party name or a user's display name, so all of them are someone's free text.
     */
    private String payload(String toEmail, String toName, String subject, String htmlContent)
            throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode sender = root.putObject("sender");
        sender.put("email", senderEmail);
        sender.put("name", senderName);
        ObjectNode recipient = root.putArray("to").addObject();
        recipient.put("email", toEmail);
        recipient.put("name", toName);
        root.put("subject", subject);
        root.put("htmlContent", htmlContent);
        return objectMapper.writeValueAsString(root);
    }
}
