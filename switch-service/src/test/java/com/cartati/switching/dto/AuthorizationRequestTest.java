package com.cartati.switching.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;

import com.cartati.switching.domain.Channel;
import com.cartati.switching.support.SwitchFixtures;

class AuthorizationRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void a_complete_card_request_is_valid() {
        assertThat(validator.validate(SwitchFixtures.request(UUID.randomUUID(), 1250))).isEmpty();
    }

    @Test
    void the_cvv_is_required_for_pos_and_ecommerce() {
        AuthorizationRequest r = SwitchFixtures.request(UUID.randomUUID(), 1250);
        AuthorizationRequest noCvv = new AuthorizationRequest(r.transactionId(), r.acquirerId(), r.merchantId(),
                r.merchantName(), r.merchantCountry(), r.amount(), r.currency(), Channel.ECOMMERCE,
                new CardData(SwitchFixtures.BANK_C_PAN, 12, 2030, null), r.requestedAt());
        assertThat(validator.validate(noCvv)).extracting(v -> v.getPropertyPath().toString())
                .contains("cvvPresentWhenRequired");
    }

    @Test
    void the_wallet_channel_is_refused_until_the_token_service_exists() {
        AuthorizationRequest wallet = SwitchFixtures.request(UUID.randomUUID(), 1250, SwitchFixtures.BANK_C_PAN,
                Channel.WALLET);
        assertThat(validator.validate(wallet)).extracting(v -> v.getPropertyPath().toString())
                .contains("channelSupported");
    }

    @Test
    void card_data_never_prints_the_pan_or_the_cvv() {
        String text = SwitchFixtures.request(UUID.randomUUID(), 1250).toString();
        assertThat(text).doesNotContain(SwitchFixtures.BANK_C_PAN).doesNotContain("cvv=123");
    }
}
