package com.cartati.token.contract;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.token.PostgresIntegrationTest;
import com.cartati.token.dto.CardData;
import com.cartati.token.dto.ProvisioningRequest;
import com.cartati.token.support.Contracts;
import com.cartati.token.support.TestJwt;
import com.cartati.token.support.TokenFixtures;
import com.cartati.token.support.WalletSteps;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Fournisseur : requêtes et réponses du token-service validées contre {@code token.yaml} (spec épinglée). */
class TokenContractTest extends PostgresIntegrationTest {

    static final OpenApiInteractionValidator SPEC = Contracts.validator("token.yaml");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    /** Corps tel qu'un client l'écrit : les champs absents ne sont pas envoyés. */
    private String body(Object value) throws Exception {
        return json.copy().setSerializationInclusion(JsonInclude.Include.NON_NULL).writeValueAsString(value);
    }

    @Test
    void provisioning_list_and_suspension_follow_the_contract() throws Exception {
        UUID user = UUID.randomUUID();
        String request = body(TokenFixtures.provisioning(UUID.randomUUID(), user, "pixel-8"));
        String created = mvc.perform(post("/api/token/tokens").with(TestJwt.issuer())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC))
                .andReturn().getResponse().getContentAsString();
        String token = json.readTree(created).get("token").asText();

        mvc.perform(get("/api/token/tokens").with(TestJwt.cardholder(user)))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC));
        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.cardholder(user)))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SPEC));
    }

    @Test
    void cryptogram_and_detokenization_follow_the_contract() throws Exception {
        WalletSteps wallet = new WalletSteps(mvc, json);
        UUID user = UUID.randomUUID();
        String token = wallet.provision(user);
        wallet.requestCryptogram(token, user, 1250)
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC));
        var qr = wallet.cryptogram(token, user, 1250);
        UUID payment = UUID.randomUUID();
        wallet.detokenize(payment, qr, 1250)
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC));
        wallet.detokenize(UUID.randomUUID(), qr, 1250)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(openApi().isValid(SPEC));
        wallet.requestCryptogram(token, UUID.randomUUID(), 1250)
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SPEC));
        mvc.perform(delete("/api/token/tokens/{token}", token).with(TestJwt.issuer())).andExpect(status().isNoContent());
        wallet.requestCryptogram(token, user, 1250)
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC));
        wallet.detokenize(UUID.randomUUID(), "9900000000000000", qr.get("cryptogram").asText(), 1, 1250)
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC));
    }

    @Test
    void errors_follow_the_contract() throws Exception {
        // Conforme au schéma mais clé de Luhn fausse : refusé par le service (400 VALIDATION_ERROR)
        ProvisioningRequest wrongLuhn = new ProvisioningRequest(UUID.randomUUID(), UUID.randomUUID(), null, "pixel-8",
                new CardData(TokenFixtures.PAN.substring(0, 15) + ((TokenFixtures.PAN.charAt(15) - '0' + 1) % 10),
                        12, 2030, null));
        mvc.perform(post("/api/token/tokens").with(TestJwt.issuer())
                        .contentType(MediaType.APPLICATION_JSON).content(body(wrongLuhn)))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SPEC));
        mvc.perform(post("/api/token/tokens").with(TestJwt.switchService()).contentType(MediaType.APPLICATION_JSON)
                        .content(body(TokenFixtures.provisioning(UUID.randomUUID(), null, "pixel-8"))))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SPEC));
        mvc.perform(delete("/api/token/tokens/{token}", "9900000000000000").with(TestJwt.issuer()))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC));
    }
}
