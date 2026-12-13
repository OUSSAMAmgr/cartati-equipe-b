package com.cartati.token.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Parcours du portefeuille via l'API : provisioning (émetteur), cryptogramme (porteur), détokenisation (switch). */
public record WalletSteps(MockMvc mvc, ObjectMapper json) {

    public String provision(UUID userId) throws Exception {
        String body = mvc.perform(post("/api/token/tokens").with(TestJwt.issuer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(TokenFixtures.provisioning(UUID.randomUUID(), userId, "pixel-8"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("token").asText();
    }

    public ResultActions requestCryptogram(String token, UUID userId, long amount) throws Exception {
        return mvc.perform(post("/api/token/tokens/{token}/cryptograms", token).with(TestJwt.cardholder(userId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + ",\"currency\":\"MAD\"}"));
    }

    public JsonNode cryptogram(String token, UUID userId, long amount) throws Exception {
        String body = requestCryptogram(token, userId, amount).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    public ResultActions detokenize(UUID transactionId, String token, String cryptogram, long atc, long amount)
            throws Exception {
        String body = "{\"transactionId\":\"" + transactionId + "\",\"token\":\"" + token + "\",\"cryptogram\":\""
                + cryptogram + "\",\"atc\":" + atc + ",\"amount\":" + amount + "}";
        return mvc.perform(post("/api/token/detokenize").with(TestJwt.switchService())
                .header("X-Transaction-Id", transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    public ResultActions detokenize(UUID transactionId, JsonNode qr, long amount) throws Exception {
        return detokenize(transactionId, qr.get("token").asText(), qr.get("cryptogram").asText(),
                qr.get("atc").asLong(), amount);
    }
}
