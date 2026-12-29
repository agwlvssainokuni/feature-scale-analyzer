package cherry.fsa.cli;

import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;

/** 入口。 */
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        Console console = new Console(writer(System.out), writer(System.err));
        Environment environment =
                new Environment(Path.of("").toAbsolutePath(), Clock.systemUTC(), new SecureRandom());
        System.exit(new FsaCommandLine(console, environment).run(args));
    }

    private static PrintWriter writer(PrintStream stream) {
        return new PrintWriter(stream, true, stream.charset());
    }
}
