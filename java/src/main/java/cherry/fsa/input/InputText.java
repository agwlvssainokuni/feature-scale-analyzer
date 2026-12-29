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

package cherry.fsa.input;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** 定義・設定・ビルド定義・中間データの読み込みの入口。ソース以外の入力は、すべてここを通して大きさを限る。 */
public final class InputText {

    public static final int MAX_BYTES = 10 * 1024 * 1024;

    private static final int BUFFER_SIZE = 64 * 1024;

    private InputText() {}

    /** 大きさの上限つきでバイト列を読む。 */
    public static byte[] readBytes(Path file) {
        if (!Files.exists(file)) {
            throw problem(file, null, "ファイルがありません。", "ファイルの場所を確かめてください。");
        }
        if (!Files.isRegularFile(file)) {
            throw problem(file, null, "通常のファイルではありません。", "ディレクトリなどではなく、ファイルを指定してください。");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            // 大きさの属性は当てにせず、読みながら数える
            for (int length = in.read(buffer); length >= 0; length = in.read(buffer)) {
                if (bytes.size() + length > MAX_BYTES) {
                    throw problem(file, null, "ファイルが大きすぎます（上限 10 MB）。", "10 MB までのファイルにしてください。");
                }
                bytes.write(buffer, 0, length);
            }
        } catch (IOException e) {
            throw problem(
                    file,
                    null,
                    "ファイルを読めません（" + e.getClass().getSimpleName() + "）。",
                    "ファイルの権限を確かめてください。");
        }
        return bytes.toByteArray();
    }

    /** UTF-8 として厳密に読む。先頭の BOM は除く。 */
    public static String readText(Path file) {
        byte[] bytes = readBytes(file);
        int invalidAt = firstInvalidByte(bytes);
        if (invalidAt >= 0) {
            throw problem(
                    file, lineOf(bytes, invalidAt), "UTF-8 として読めないバイトがあります。", "ファイルを UTF-8 で保存してください。");
        }
        return decodeLenient(bytes);
    }

    /** 読めないバイトを U+FFFD に置き換えて読む。先頭の BOM は除く。 */
    public static String decodeLenient(byte[] bytes) {
        int start = hasBom(bytes) ? 3 : 0;
        return new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
    }

    public static boolean hasBom(byte[] bytes) {
        return bytes.length >= 3
                && bytes[0] == (byte) 0xEF
                && bytes[1] == (byte) 0xBB
                && bytes[2] == (byte) 0xBF;
    }

    /** UTF-8 として読めない最初のバイトの位置。すべて読めれば -1。 */
    public static int firstInvalidByte(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer out = CharBuffer.allocate(BUFFER_SIZE);
        while (true) {
            CoderResult result = decoder.decode(in, out, true);
            if (result.isError()) {
                return in.position();
            }
            if (result.isUnderflow()) {
                return -1;
            }
            out.clear();
        }
    }

    /** バイトの位置の行の番号（1 から）。LF・CRLF・CR を行の終わりとする。 */
    public static int lineOf(byte[] bytes, int position) {
        int line = 1;
        for (int i = 0; i < position; i++) {
            if (bytes[i] == '\n' || (bytes[i] == '\r' && !(i + 1 < bytes.length && bytes[i + 1] == '\n'))) {
                line++;
            }
        }
        return line;
    }

    /** ファイル名の拡張子が、小文字で書いた候補のどれか（大文字と小文字は区別しない）。 */
    static boolean hasExtension(Path file, String... extensions) {
        String name = String.valueOf(file.getFileName()).toLowerCase(java.util.Locale.ROOT);
        return Arrays.stream(extensions).anyMatch(name::endsWith);
    }

    private static InputException problem(Path file, Integer line, String reason, String fix) {
        return new InputException(DisplayText.quote(file.toString()), line, null, reason, fix);
    }
}
