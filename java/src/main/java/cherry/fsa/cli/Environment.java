package cherry.fsa.cli;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Properties;
import java.util.random.RandomGenerator;

/** 実行ごとに変わるもの。テストでは決まった値を渡す。 */
record Environment(Path workingDirectory, Clock clock, RandomGenerator random) {

    /** ビルドのときに埋めた版。 */
    static String toolVersion() {
        Properties properties = new Properties();
        try (InputStream in = Environment.class.getResourceAsStream("/fsa-version.properties")) {
            properties.load(in);
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("cannot read fsa-version.properties", e);
        }
        return properties.getProperty("version");
    }
}
