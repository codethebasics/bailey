package io.sector7.bailey.app.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 hex da chave crua recebida no header Authorization. api_keys
 * guarda so o hash (ARCHITECTURE.md secao 9) - quem gera uma chave nova
 * (fora do escopo de M1, ver docs/IMPLEMENTATION_CHECKLIST.md) precisa
 * aplicar o mesmo hash antes de inserir na tabela.
 */
public final class ApiKeyHasher {

    private ApiKeyHasher() {
    }

    public static String hash(String rawKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nao disponivel", e);
        }
    }
}
