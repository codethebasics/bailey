package io.sector7.bailey.app.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyHasherTest {

    @Test
    void sameRawKeyAlwaysProducesTheSameHash() {
        assertThat(ApiKeyHasher.hash("chave-n8n-abc")).isEqualTo(ApiKeyHasher.hash("chave-n8n-abc"));
    }

    @Test
    void differentRawKeysProduceDifferentHashes() {
        assertThat(ApiKeyHasher.hash("chave-1")).isNotEqualTo(ApiKeyHasher.hash("chave-2"));
    }

    @Test
    void rawKeyIsNeverPresentInTheHash() {
        assertThat(ApiKeyHasher.hash("minha-chave-secreta")).doesNotContain("minha-chave-secreta");
    }
}
