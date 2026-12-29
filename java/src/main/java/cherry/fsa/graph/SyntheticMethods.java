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

package cherry.fsa.graph;

import cherry.fsa.core.MethodSignature;
import cherry.fsa.measure.MethodUnit;
import cherry.fsa.measure.Structure;
import cherry.fsa.measure.StructureAnalyzer;
import cherry.fsa.measure.TypeUnit;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** ソースに書かれていないメソッド：既定のコンストラクタ、record の正準コンストラクタ、static の初期化。 */
final class SyntheticMethods {

    private final Map<TypeUnit, MethodSignature> constructors = new HashMap<>();
    private final Map<TypeUnit, MethodSignature> staticInitializers = new HashMap<>();

    SyntheticMethods(Structure structure, TypeHierarchy hierarchy) {
        for (TypeUnit type : structure.types()) {
            if (type.node() instanceof TypeDeclaration<?> declaration) {
                addConstructor(structure, hierarchy, type, declaration);
                if (hasStaticInitializer(type, declaration)) {
                    staticInitializers.put(
                            type, MethodSignature.of(type.fqcn(), MethodSignature.STATIC_INITIALIZER, List.of()));
                }
            }
        }
    }

    private void addConstructor(
            Structure structure, TypeHierarchy hierarchy, TypeUnit type, TypeDeclaration<?> declaration) {
        List<MethodUnit> written = hierarchy.constructorsOf(type);
        List<String> parameters;
        if (declaration instanceof RecordDeclaration definition) {
            parameters =
                    StructureAnalyzer.parameterTypes(structure.typeNames(), definition.getParameters(), definition);
            if (written.stream().anyMatch(c -> c.signature().parameterTypes().equals(parameters))) {
                return;
            }
        } else if ((type.kind() == TypeUnit.Kind.CLASS || type.kind() == TypeUnit.Kind.ENUM) && written.isEmpty()) {
            parameters = List.of();
        } else {
            return;
        }
        constructors.put(type, MethodSignature.of(type.fqcn(), MethodSignature.CONSTRUCTOR, parameters));
    }

    private static boolean hasStaticInitializer(TypeUnit type, TypeDeclaration<?> declaration) {
        if (type.kind() == TypeUnit.Kind.ANNOTATION) {
            return false;
        }
        if (declaration instanceof EnumDeclaration enumeration
                && !enumeration.getEntries().isEmpty()) {
            return true;
        }
        return declaration.getMembers().stream().anyMatch(member -> isStaticInitialization(type, member));
    }

    /** static のフィールドの初期化か、static の初期化ブロックか。 */
    static boolean isStaticInitialization(TypeUnit type, BodyDeclaration<?> member) {
        return switch (member) {
            case FieldDeclaration field ->
                (field.isStatic() || type.kind() == TypeUnit.Kind.INTERFACE)
                        && field.getVariables().stream()
                                .anyMatch(v -> v.getInitializer().isPresent());
            case InitializerDeclaration block -> block.isStatic();
            default -> false;
        };
    }

    /** 書かれていない既定か正準のコンストラクタ。なければ null。 */
    MethodSignature constructor(TypeUnit type) {
        return constructors.get(type);
    }

    /** 書かれていない static の初期化。なければ null。 */
    MethodSignature staticInitializer(TypeUnit type) {
        return staticInitializers.get(type);
    }

    List<MethodSignature> all() {
        return Stream.concat(constructors.values().stream(), staticInitializers.values().stream())
                .sorted()
                .toList();
    }
}
