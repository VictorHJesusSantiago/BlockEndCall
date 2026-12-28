package com.blockendcall.service;

import com.blockendcall.dto.response.WebhookResponse;
import com.blockendcall.entity.Webhook;
import com.blockendcall.event.NumberConfirmedEvent;
import com.blockendcall.exception.ResourceNotFoundException;
import com.blockendcall.repository.WebhookRepository;
import com.blockendcall.security.PublicAddressDnsResolver;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class WebhookService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final WebhookRepository webhookRepository;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final PublicAddressDnsResolver dnsResolver;

    public WebhookResponse register(String url, String secret) {
        validateWebhookUrl(url);
        Webhook webhook = webhookRepository.save(
                Webhook.builder().url(url).secret(secret).build());
        return WebhookResponse.from(webhook);
    }

    public List<WebhookResponse> listAll() {
        return webhookRepository.findAll().stream()
                .map(WebhookResponse::from)
                .toList();
    }

    public void deactivate(Long id) {
        Webhook webhook = webhookRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook not found: " + id));
        webhook.setActive(false);
        webhookRepository.save(webhook);
    }

    /**
     * Delivers events after commit so consumers see the persisted confirmation.
     * The configured HTTP client has finite timeouts and does not follow redirects.
     */
    @Async("webhookExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void notifyConfirmed(NumberConfirmedEvent event) {
        List<Webhook> active = webhookRepository.findAllByActiveTrue();
        if (active.isEmpty()) return;

        Map<String, Object> payload = Map.of(
                "event", "NUMBER_CONFIRMED",
                "phoneNumber", event.phoneNumber(),
                "category", event.category(),
                "reportCount", event.reportCount());

        final String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize webhook payload", e);
            return;
        }

        for (Webhook webhook : active) {
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                if (webhook.getSecret() != null) {
                    headers.set("X-BlockEndCall-Signature", "sha256=" + sign(webhook.getSecret(), body));
                }
                HttpEntity<String> entity = new HttpEntity<>(body, headers);
                restTemplate.postForEntity(webhook.getUrl(), entity, String.class);
            } catch (Exception e) {
                log.warn("Webhook delivery failed for id {}: {}", webhook.getId(), e.getMessage());
            }
        }
    }

    private String sign(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] hmac = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmac);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute webhook signature", e);
        }
    }

    private void validateWebhookUrl(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid webhook URL");
        }

        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("Webhook URL must use HTTPS");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must include a valid host");
        }
        if (uri.getRawUserInfo() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("Webhook URL must not contain credentials or a fragment");
        }

        dnsResolver.validate(host);
    }
}
