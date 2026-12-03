package net.hollowcube.mapmaker.event.christmas;

import com.google.gson.JsonParser;
import net.hollowcube.mapmaker.cosmetic.Cosmetic;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Result;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.codec.Transcoder;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

public record ChristmasConfig(String id, List<Day> days, List<Reward> rewards) {
    private static final Logger logger = LoggerFactory.getLogger(ChristmasConfig.class);

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    public record Day(int day, String mapId, String mapName, String hint) {
        static final StructCodec<Day> CODEC = StructCodec.struct(
            "day", Codec.INT, Day::day,
            "mapId", Codec.STRING, Day::mapId,
            "mapName", Codec.STRING, Day::mapName,
            "hint", Codec.STRING, Day::hint,
            Day::new
        );
    }

    public record Reward(int count, Cosmetic cosmetic) {
        private record Raw(int count, String cosmetic) {
            static final StructCodec<Raw> CODEC = StructCodec.struct(
                "count", Codec.INT, Raw::count,
                "cosmetic", Codec.STRING, Raw::cosmetic,
                Raw::new
            );
        }
    }

    private record Raw(List<Day> days, List<Reward.Raw> rewards) {
        static final StructCodec<Raw> CODEC = StructCodec.struct(
            "days", Day.CODEC.list(), Raw::days,
            "rewards", Reward.Raw.CODEC.list(), Raw::rewards,
            Raw::new
        );
    }

    public @Nullable Day day(int day) {
        for (var entry : days) {
            if (entry.day == day) return entry;
        }
        return null;
    }

    /// The given day if it is in this map, or with `day` 0 the first day in this map.
    public @Nullable Day dayForMap(String mapId, int day) {
        for (var entry : days) {
            if (entry.mapId.equals(mapId) && (day == 0 || entry.day == day)) return entry;
        }
        return null;
    }

    public List<Cosmetic> rewardsFor(int count) {
        return rewards.stream()
            .filter(reward -> reward.count == count)
            .map(Reward::cosmetic)
            .toList();
    }

    static @Nullable ChristmasConfig load(int year, String key) {
        var id = "christmas_" + year;
        try {
            String text;
            try (var plain = ChristmasConfig.class.getResourceAsStream("/events/" + id + ".json")) {
                if (plain != null) {
                    text = new String(plain.readAllBytes(), StandardCharsets.UTF_8);
                } else {
                    try (
                        var encrypted = ChristmasConfig.class.getResourceAsStream(
                            "/events/" + id + ".json.enc"
                        )
                    ) {
                        if (encrypted == null) return null;
                        if (key.isEmpty()) {
                            logger.warn("{} is encrypted but no events key is configured", id);
                            return null;
                        }
                        text = decrypt(encrypted.readAllBytes(), key);
                    }
                }
            }
            return parse(id, text);
        } catch (Exception e) {
            logger.error("failed to load {}", id, e);
            return null;
        }
    }

    static ChristmasConfig parse(String id, String text) {
        var result = Raw.CODEC.decode(Transcoder.JSON, JsonParser.parseString(text));
        if (!(result instanceof Result.Ok(var raw)))
            throw new IllegalArgumentException(((Result.Error<?>) result).message());

        var rewards = raw.rewards.stream()
            .map(reward -> {
                var cosmetic = Cosmetic.byPath(reward.cosmetic);
                if (cosmetic == null)
                    throw new IllegalArgumentException("unknown cosmetic " + reward.cosmetic);
                return new Reward(reward.count, cosmetic);
            })
            .toList();
        return new ChristmasConfig(id, raw.days, rewards);
    }

    static String decrypt(byte[] data, String key) throws Exception {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
            Cipher.DECRYPT_MODE,
            new SecretKeySpec(Base64.getDecoder().decode(key), "AES"),
            new GCMParameterSpec(TAG_BITS, data, 0, IV_LENGTH)
        );
        var plain = cipher.doFinal(Arrays.copyOfRange(data, IV_LENGTH, data.length));
        return new String(plain, StandardCharsets.UTF_8);
    }

}
