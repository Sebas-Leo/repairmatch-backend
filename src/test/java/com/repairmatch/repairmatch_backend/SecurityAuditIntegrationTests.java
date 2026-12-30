package com.repairmatch.repairmatch_backend;

import com.repairmatch.repairmatch_backend.identity.DiditProperties;
import com.repairmatch.repairmatch_backend.model.ApplianceType;
import com.repairmatch.repairmatch_backend.model.IdentityStatus;
import com.repairmatch.repairmatch_backend.model.Proposal;
import com.repairmatch.repairmatch_backend.model.Request;
import com.repairmatch.repairmatch_backend.model.Role;
import com.repairmatch.repairmatch_backend.model.User;
import com.repairmatch.repairmatch_backend.repository.RefreshTokenRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Adversarial security proofs for the intentionally vulnerable branches.
 * Each test asserts the secure behavior, so it fails while the vulnerability is present.
 */
class SecurityAuditIntegrationTests extends BackendTestSupport {

    private static final String PASSWORD = "PruebaLocal2026!";

    @Autowired
    DiditProperties diditProperties;

    @Autowired
    RefreshTokenRepository refreshTokens;

    @AfterEach
    void removeRefreshTokens() {
        refreshTokens.deleteAll();
    }

    @Test
    void loginLockoutIsAppliedAcrossEmailCaseVariants() throws Exception {
        String local = "lockout" + UUID.randomUUID().toString().replace("-", "");
        String email = local + "@example.com";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Lockout\",\"email\":\"" + email + "\",\"password\":\""
                                + PASSWORD + "\",\"role\":\"CLIENT\"}"))
                .andExpect(status().isCreated());

        String[] variants = {
                email,
                local.toUpperCase(Locale.ROOT) + "@example.com",
                local + "@EXAMPLE.COM"
        };
        for (int attempt = 0; attempt < 10; attempt++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + variants[attempt % variants.length]
                                    + "\",\"password\":\"WrongPassword2026!\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void corsRejectsOriginsThatOnlyShareAnAllowedPrefix() throws Exception {
        mvc.perform(options("/api/users/me")
                        .header("Origin", "http://localhost:30001")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void acceptingAProposalWhoseAvailabilityAlreadyPassedTodayIsRejected() throws Exception {
        User owner = user(Role.CLIENT);
        ApplianceType type = type();
        User tech = technician(type, LAT, LON);
        Request request = request(owner, type);
        request.setStatus(Request.RequestStatus.CON_PROPUESTAS);
        requests.saveAndFlush(request);
        LocalDateTime earlierToday = LocalDate.now().atStartOfDay();
        Proposal proposal = proposals.saveAndFlush(new Proposal(
                request, tech, new BigDecimal("45.50"), earlierToday, "Diagnostic visit"));

        mvc.perform(post("/api/proposals/{id}/accept", proposal.getId())
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isConflict());

        assertThat(services.count()).isZero();
    }

    @Test
    void recommendedRequestsExcludeClosedRequests() throws Exception {
        User owner = user(Role.CLIENT);
        ApplianceType type = type();
        User tech = technician(type, LAT, LON);
        Request open = requests.saveAndFlush(Request.builder().client(owner).applianceType(type)
                .originalDescription("Open request").brand("Test").model("One")
                .latitude(LAT).longitude(LON).status(Request.RequestStatus.PUBLICADA).build());
        for (Request.RequestStatus closed : new Request.RequestStatus[]{
                Request.RequestStatus.CERRADA, Request.RequestStatus.CANCELADA, Request.RequestStatus.EXPIRADA}) {
            requests.saveAndFlush(Request.builder().client(owner).applianceType(type)
                    .originalDescription("Closed " + closed).brand("Test").model("One")
                    .latitude(LAT).longitude(LON).status(closed).build());
        }

        mvc.perform(get("/api/technicians/me/recommended-requests")
                        .header("Authorization", bearer(tech)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].request.requestId").value(open.getId()));
    }

    @Test
    void staleWebhookSignatureCannotBeReplayedThroughThePreviousHeader() throws Exception {
        String secret = "whsec_security_audit";
        String previousSecret = diditProperties.getWebhookSecret();
        diditProperties.setWebhookSecret(secret);
        try {
            User user = user(Role.CLIENT);
            user.setIdentityStatus(IdentityStatus.PENDING);
            user.setIdentitySessionId("sess-replay");
            users.saveAndFlush(user);
            String body = "{\"webhook_type\":\"status.updated\",\"session_id\":\"sess-replay\","
                    + "\"status\":\"Approved\",\"vendor_data\":\"" + user.getId() + "\"}";
            long stale = Instant.now().minusSeconds(3600).getEpochSecond();

            mvc.perform(post("/api/verification/identity/webhook")
                            .contentType(MediaType.APPLICATION_JSON).content(body)
                            .header("X-Timestamp", String.valueOf(stale))
                            .header("X-Signature-Previous", hmacHex(body, secret)))
                    .andExpect(status().isUnauthorized());

            assertThat(users.findById(user.getId()).orElseThrow().getIdentityStatus())
                    .isEqualTo(IdentityStatus.PENDING);
        } finally {
            diditProperties.setWebhookSecret(previousSecret);
        }
    }

    private static String hmacHex(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        StringBuilder hex = new StringBuilder();
        for (byte b : mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
