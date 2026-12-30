package com.repairmatch.repairmatch_backend;

import com.repairmatch.repairmatch_backend.config.CorsConfig;
import com.repairmatch.repairmatch_backend.identity.DiditProperties;
import com.repairmatch.repairmatch_backend.model.ApplianceType;
import com.repairmatch.repairmatch_backend.model.IdentityStatus;
import com.repairmatch.repairmatch_backend.model.Proposal;
import com.repairmatch.repairmatch_backend.model.Request;
import com.repairmatch.repairmatch_backend.model.Role;
import com.repairmatch.repairmatch_backend.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Variants of the audited flaws that the original proofs do not reach, and the legitimate use next to each one. */
class SecurityHardeningIntegrationTests extends BackendTestSupport {

    private static final String SECRET = "whsec_hardening";

    @Autowired
    DiditProperties didit;
    private String configuredSecret;

    @BeforeEach
    void configureWebhook() {
        configuredSecret = didit.getWebhookSecret();
        didit.setWebhookSecret(SECRET);
    }

    @AfterEach
    void restoreWebhook() {
        didit.setWebhookSecret(configuredSecret);
    }

    // ---- CORS ----

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000.attacker.example", "http://localhost:51730", "https://localhost:3000"})
    void corsRejectsLookalikeOrigins(String origin) throws Exception {
        preflight(origin).andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000", "http://localhost:5173"})
    void corsStillAcceptsTheConfiguredOrigins(String origin) throws Exception {
        preflight(origin).andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", origin));
    }

    @Test
    void aDeployedOriginDoesNotAllowDomainsThatStartWithIt() {
        CorsConfiguration cors = ((UrlBasedCorsConfigurationSource) new CorsConfig()
                .corsConfigurationSource("https://repairmatch.example")).getCorsConfigurations().get("/api/**");
        assertThat(cors.checkOrigin("https://repairmatch.example")).isEqualTo("https://repairmatch.example");
        assertThat(cors.checkOrigin("https://repairmatch.example.attacker.test")).isNull();
    }

    private ResultActions preflight(String origin) throws Exception {
        return mvc.perform(options("/api/users/me").header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization"));
    }

    // ---- Proposal availability ----

    @Test
    void aProposalAvailableOneMinuteAgoCannotBeAccepted() throws Exception {
        Fixture f = proposalAvailableAt(LocalDateTime.now().minusMinutes(1));
        mvc.perform(post("/api/proposals/{id}/accept", f.proposalId()).header("Authorization", bearer(f.owner())))
                .andExpect(status().isConflict());
        assertThat(services.count()).isZero();
        assertThat(proposals.findById(f.proposalId()).orElseThrow().getStatus()).isEqualTo(Proposal.Status.PENDING);
    }

    @Test
    void aProposalAvailableInAFewMinutesCanStillBeAccepted() throws Exception {
        Fixture f = proposalAvailableAt(LocalDateTime.now().plusMinutes(5));
        accept(f.proposalId(), f.owner());
        assertThat(services.count()).isEqualTo(1);
    }

    private record Fixture(User owner, long proposalId) {
    }

    private Fixture proposalAvailableAt(LocalDateTime availableAt) {
        User owner = user(Role.CLIENT);
        ApplianceType type = type();
        User technician = technician(type, LAT, LON);
        Request request = request(owner, type);
        request.setStatus(Request.RequestStatus.CON_PROPUESTAS);
        requests.saveAndFlush(request);
        Proposal proposal = proposals.saveAndFlush(
                new Proposal(request, technician, new BigDecimal("45.50"), availableAt, "Diagnostic visit"));
        return new Fixture(owner, proposal.getId());
    }

    // ---- Deleted accounts ----

    @Test
    void aDeletedAccountCannotKeepReadingReputationWithItsOldToken() throws Exception {
        User technician = technician(type(), LAT, LON);
        User deleted = user(Role.CLIENT);
        String token = bearer(deleted);
        mvc.perform(get("/api/technicians/{id}/reputation", technician.getId()).header("Authorization", token))
                .andExpect(status().isOk());
        users.delete(deleted);
        mvc.perform(get("/api/technicians/{id}/reputation", technician.getId()).header("Authorization", token))
                .andExpect(status().isUnauthorized());
    }

    // ---- Webhook replay ----

    /** X-Timestamp is not signed, so whoever captured an old delivery can rewrite it; the body timestamp is signed. */
    @Test
    void anOldApprovalCannotBeReplayedByRewritingTheTimestampHeader() throws Exception {
        User user = pendingUser();
        long now = Instant.now().getEpochSecond();
        deliver(approval(user, now - 3600), now).andExpect(status().isUnauthorized());
        assertThat(users.findById(user.getId()).orElseThrow().getIdentityStatus()).isEqualTo(IdentityStatus.PENDING);
    }

    @Test
    void aFreshApprovalIsApplied() throws Exception {
        User user = pendingUser();
        long now = Instant.now().getEpochSecond();
        deliver(approval(user, now), now).andExpect(status().isOk());
        assertThat(users.findById(user.getId()).orElseThrow().getIdentityStatus()).isEqualTo(IdentityStatus.VERIFIED);
    }

    private User pendingUser() {
        User user = user(Role.CLIENT);
        user.setIdentityStatus(IdentityStatus.PENDING);
        user.setIdentitySessionId("sess-hardening");
        return users.saveAndFlush(user);
    }

    private static String approval(User user, long timestamp) {
        return "{\"webhook_type\":\"status.updated\",\"session_id\":\"sess-hardening\",\"status\":\"Approved\","
                + "\"timestamp\":" + timestamp + ",\"vendor_data\":\"" + user.getId() + "\"}";
    }

    private ResultActions deliver(String body, long timestamp) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        return mvc.perform(post("/api/verification/identity/webhook").contentType(MediaType.APPLICATION_JSON)
                .content(body).header("X-Timestamp", String.valueOf(timestamp)).header("X-Signature", signature));
    }
}
