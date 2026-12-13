package dev.itokey.securerag.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiTokenServiceTest {

    @Test
    void tokenHasPrefixAndEnoughEntropy() {
        String t = ApiTokenService.newToken();
        assertThat(t).startsWith("srk_").hasSize(4 + 43);     // 32 字节 Base64URL 无填充 = 43 字符
        assertThat(ApiTokenService.newToken()).isNotEqualTo(t);
    }

    @Test
    void sha256IsStable() {
        assertThat(ApiTokenService.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
