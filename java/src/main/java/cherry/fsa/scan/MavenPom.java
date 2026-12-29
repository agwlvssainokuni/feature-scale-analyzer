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

package cherry.fsa.scan;

import cherry.fsa.core.DisplayText;
import cherry.fsa.core.InputException;
import cherry.fsa.input.InputText;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** {@code pom.xml} の {@code /project/modules/module} だけを読む。外部の実体も親の pom も読まない。 */
final class MavenPom {

    private static final int MAX_DEPTH = 64;
    private static final List<String> MODULE_PATH = List.of("project", "modules", "module");
    private static final String FIX = "pom.xml を正しい XML に直してください。";

    record ModuleElement(String value, int line) {}

    private MavenPom() {}

    static List<ModuleElement> modules(Path pom) {
        byte[] bytes = InputText.readBytes(pom);
        List<ModuleElement> modules = new ArrayList<>();
        Deque<String> path = new ArrayDeque<>();
        StringBuilder text = null;
        int line = 0;
        try {
            XMLStreamReader reader = factory().createXMLStreamReader(new ByteArrayInputStream(bytes));
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        path.addLast(reader.getLocalName());
                        if (path.size() > MAX_DEPTH) {
                            throw problem(pom, lineOf(reader), "要素の入れ子が深すぎます（上限 64 段）。");
                        }
                        if (MODULE_PATH.equals(List.copyOf(path))) {
                            text = new StringBuilder();
                            line = lineOf(reader);
                        }
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (text != null && path.size() == MODULE_PATH.size()) {
                            text.append(reader.getText());
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (text != null && path.size() == MODULE_PATH.size()) {
                            if (!text.toString().isBlank()) {
                                modules.add(new ModuleElement(text.toString().strip(), line));
                            }
                            text = null;
                        }
                        path.removeLast();
                    }
                    case XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE ->
                        throw problem(pom, lineOf(reader), "DOCTYPE か実体の参照があります。");
                    default -> {
                        // 読まない
                    }
                }
            }
        } catch (XMLStreamException e) {
            Integer at = e.getLocation() == null ? null : e.getLocation().getLineNumber();
            throw problem(pom, at, "XML として読めません（" + DisplayText.quote(e.getMessage()) + "）。");
        }
        return modules;
    }

    private static XMLInputFactory factory() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }

    private static int lineOf(XMLStreamReader reader) {
        return reader.getLocation().getLineNumber();
    }

    private static InputException problem(Path pom, Integer line, String reason) {
        return new InputException(DisplayText.quote(pom.toString()), line, null, reason, FIX);
    }
}
