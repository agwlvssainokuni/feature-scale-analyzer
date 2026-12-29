/*
 * Copyright 2026 agwlvssainokuni
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package cherry.fsa.cli;

import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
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
        return new PrintWriter(stream, true, charset(stream.charset()));
    }

    /**
     * 画面に書く文字コード。OS に合わせるが、日本語を表せないとき（英語の Windows や、LANG=C の Linux）は、
     * すべて ? になってしまうので UTF-8 にする。
     */
    static Charset charset(Charset environment) {
        return environment.canEncode() && environment.newEncoder().canEncode("日本語：")
                ? environment
                : StandardCharsets.UTF_8;
    }
}
