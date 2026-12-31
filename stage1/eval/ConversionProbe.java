package app.mozckbd;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public class ConversionProbe {
    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] unpack(Path assets, Path profile, String name) {
        byte[] destination = utf8(profile.resolve(name + ".data").toString());
        if (!Engine.nativeUnpack(utf8(assets.resolve(name + ".kp").toString()), destination)) {
            throw new IllegalStateException("Cannot unpack " + name + ".kp");
        }
        return destination;
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of(args[0]).toAbsolutePath().toString());
        Path assets = Path.of(args[1]).toAbsolutePath();
        Path profile = Path.of(args[2]).toAbsolutePath();
        Mozc.nativeInit(utf8(assets.resolve("mozc.data").toString()), utf8(profile.toString()));
        for (String[] table : new String[][] {
            {"fixdata", "kana"}, {"worddata", "word"}, {"stemdata", "stem"}
        }) {
            byte[] data = unpack(assets, profile, table[1]);
            String command = table[0] + "\t" + new String(data, StandardCharsets.UTF_8);
            if (!new String(Mozc.nativeEval(utf8(command)), StandardCharsets.UTF_8).equals("{}")) {
                throw new IllegalStateException("Cannot load " + table[1] + " table");
            }
        }
        for (String language : new String[] {"en", "de"}) {
            if (!English.nativeInit(unpack(assets, profile, language))) {
                throw new IllegalStateException("Cannot load " + language + " model");
            }
        }

        var clock = ManagementFactory.getThreadMXBean();
        if (!clock.isCurrentThreadCpuTimeSupported()) {
            throw new IllegalStateException("Current thread CPU time is unavailable");
        }
        clock.setThreadCpuTimeEnabled(true);
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = input.readLine()) != null) {
            String language = line.substring(0, 2);
            byte[] command = utf8(line.substring(3));
            long start = clock.getCurrentThreadCpuTime();
            byte[] answer = switch (language) {
                case "ja" -> Mozc.nativeEval(command);
                case "en" -> English.nativeEval(command, false);
                case "de" -> English.nativeEval(command, true);
                default -> throw new IllegalArgumentException(language);
            };
            long elapsed = clock.getCurrentThreadCpuTime() - start;
            System.out.println(elapsed + "\t" + new String(answer, StandardCharsets.UTF_8));
        }
    }
}

// The class and method names match the entry points in kbd_jni.cc.
class Mozc {
    static native void nativeInit(byte[] data, byte[] profile);
    static native byte[] nativeEval(byte[] line);
}

class English {
    static native boolean nativeInit(byte[] path);
    static native byte[] nativeEval(byte[] line, boolean german);
}

class Engine {
    static native boolean nativeUnpack(byte[] from, byte[] to);
}
