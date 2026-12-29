package cherry.fsa.run;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import cherry.fsa.core.InternalException;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.random.RandomGenerator;

/** 実行ごとに新しく作るディレクトリ。出力はすべてこの中に、決まった名前で書く。 */
public record RunDirectory(Path path, String runId) {

    private static final int MAX_ATTEMPTS = 16;
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    /** 出力先がなければ作り、その下に新しいディレクトリを作る。 */
    public static RunDirectory create(Path outputDirectory, Instant startedAt, RandomGenerator random) {
        try {
            Files.createDirectories(outputDirectory);
        } catch (IOException e) {
            // 記号リンクの先がディレクトリなら、そのまま使える
            if (!Files.isDirectory(outputDirectory)) {
                throw notWritable(outputDirectory, e);
            }
        }
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String runId = TIMESTAMP.format(startedAt) + "-" + String.format("%08x", random.nextInt());
            Path path = outputDirectory.resolve(runId);
            try {
                Files.createDirectory(path);
                Files.createDirectory(path.resolve("intermediate"));
                Files.createDirectory(path.resolve("result"));
                return new RunDirectory(path, runId);
            } catch (FileAlreadyExistsException e) {
                // 別の乱数でやり直す
            } catch (IOException e) {
                throw notWritable(outputDirectory, e);
            }
        }
        throw new InternalException("run id collided " + MAX_ATTEMPTS + " times in " + outputDirectory);
    }

    private static InputException notWritable(Path directory, IOException cause) {
        return new InputException(
                DisplayText.quote(directory.toString()),
                null,
                "--output-dir",
                "出力先に実行のディレクトリを作れません（" + cause.getClass().getSimpleName() + "）。",
                "書き込みのできるディレクトリを --output-dir に指定してください。");
    }

    public Path intermediate(String name) {
        return path.resolve("intermediate").resolve(name);
    }

    public Path result(String name) {
        return path.resolve("result").resolve(name);
    }

    public Path report() {
        return path.resolve("report.md");
    }
}
