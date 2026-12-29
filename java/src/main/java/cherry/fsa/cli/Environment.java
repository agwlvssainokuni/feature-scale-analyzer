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
