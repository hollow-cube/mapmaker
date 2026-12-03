package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.mapmaker.cosmetic.Emojis;
import net.hollowcube.mapmaker.cosmetic.Hats;
import net.minestom.testing.Env;
import net.minestom.testing.EnvTest;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnvTest
class ChristmasConfigTest {
    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void loadsEncryptedAndPlainConfigsAndResolvesRewards(Env env) throws Exception {
        var json = """
            {"days": [{"day": 2, "mapId": "m", "mapName": "Map", "hint": "a\\nb"},
                      {"day": 9, "mapId": "m", "mapName": "Map", "hint": "c"}],
             "rewards": [{"count": 5, "cosmetic": "hat/santa_hat"}, {"count": 5, "cosmetic": "emoji/coal"}]}""";
        var iv = new byte[12];
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
            Cipher.ENCRYPT_MODE,
            new SecretKeySpec(new byte[32], "AES"),
            new GCMParameterSpec(128, iv)
        );
        var encrypted = cipher.doFinal(json.getBytes(StandardCharsets.UTF_8));
        var data = new byte[iv.length + encrypted.length];
        System.arraycopy(encrypted, 0, data, iv.length, encrypted.length);

        var config = ChristmasConfig.parse("christmas_test", ChristmasConfig.decrypt(data, KEY));
        assertEquals(new ChristmasConfig.Day(2, "m", "Map", "a\nb"), config.dayForMap("m", 0));
        assertEquals(9, config.dayForMap("m", 9).day());
        assertNull(config.dayForMap("m", 3));
        assertNull(config.dayForMap("other", 2));
        assertEquals(List.of(Hats.SANTA_HAT, Emojis.COAL), config.rewardsFor(5));
        assertEquals(List.of(), config.rewardsFor(1));

        var plain = ChristmasConfig.load(2025, "");
        assertNotNull(plain);
        assertEquals(25, plain.days().size());
        assertEquals(List.of(Hats.SANTA_HAT), plain.rewardsFor(25));

        assertThrows(
            IllegalArgumentException.class,
            () -> ChristmasConfig.parse(
                "christmas_test",
                "{\"days\": [], \"rewards\": [{\"count\": 1, \"cosmetic\": \"hat/nope\"}]}"
            )
        );
    }
}
