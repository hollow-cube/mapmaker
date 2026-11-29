import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/// Encrypts the event configs read by ChristmasConfig (AES-256-GCM, 12 byte IV prefix).
///
///     java tools/event-crypt/EventCrypt.java keygen
///     MAPMAKER_EVENTS_KEY=... java tools/event-crypt/EventCrypt.java encrypt \
///         modules/map-runtime/src/main/resources/events/christmas_2026.json \
///         modules/map-runtime/src/main/resources/events/christmas_2026.json.enc
///     MAPMAKER_EVENTS_KEY=... java tools/event-crypt/EventCrypt.java decrypt \
///         modules/map-runtime/src/main/resources/events/christmas_2026.json.enc
void main(String[] args) throws Exception {
    if (args.length == 1 && args[0].equals("keygen")) {
        var key = new byte[32];
        new SecureRandom().nextBytes(key);
        IO.println(Base64.getEncoder().encodeToString(key));
        return;
    }

    var encodedKey = System.getenv("MAPMAKER_EVENTS_KEY");
    if (encodedKey == null || encodedKey.isEmpty()) {
        System.err.println("MAPMAKER_EVENTS_KEY is not set");
        System.exit(1);
    }
    var key = new SecretKeySpec(Base64.getDecoder().decode(encodedKey), "AES");
    var cipher = Cipher.getInstance("AES/GCM/NoPadding");

    if (args.length == 3 && args[0].equals("encrypt")) {
        var iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        var encrypted = cipher.doFinal(Files.readAllBytes(Path.of(args[1])));
        var out = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
        Files.write(Path.of(args[2]), out);
    } else if (args.length == 2 && args[0].equals("decrypt")) {
        var data = Files.readAllBytes(Path.of(args[1]));
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, data, 0, 12));
        System.out.write(cipher.doFinal(Arrays.copyOfRange(data, 12, data.length)));
        System.out.flush();
    } else {
        System.err.println("usage: keygen | encrypt <in.json> <out.json.enc> | decrypt <in.json.enc>");
        System.exit(1);
    }
}
