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

package cherry.fsa.measure;

import cherry.fsa.core.Diagnostic;
import cherry.fsa.core.DiagnosticKind;
import cherry.fsa.core.DisplayText;
import cherry.fsa.core.ImplicitRole;
import cherry.fsa.core.InternalException;
import cherry.fsa.core.LineCounts;
import cherry.fsa.core.MethodSelector;
import cherry.fsa.core.MethodSignature;
import cherry.fsa.data.FileMeasure;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Position;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.AnnotationMemberDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** ソースを構文解析して、型とメソッドを集め、行を振り分ける。{@link DeepStack} のスレッドの上で動かす。 */
public final class StructureAnalyzer {

    private static final int MAX_NESTING = 1_000;
    /** 解析できなかった理由の長さ（文字数）。ソースの断片を含むことがあるため。 */
    private static final int MAX_REASON = 2_000;

    /** 名前の重なりを区別する前の型。 */
    private record RawType(
            String declaredName,
            String relativePath,
            int line,
            TypeUnit.Kind kind,
            List<String> annotations,
            List<String> supertypes,
            Node enclosing,
            Node node) {}

    /** 名前の重なりを区別する前のメソッド。 */
    private record RawMethod(
            String name,
            List<String> parameterTypes,
            String relativePath,
            Position start,
            int endLine,
            LineCounts inMethod,
            List<String> annotations,
            MethodUnit.Kind kind,
            boolean hasBody,
            boolean isStatic,
            Node owner,
            BodyDeclaration<?> node) {}

    private final List<SourceText> sources;
    private final List<MethodSelector> entrypoints;
    private final JavaParser parser = new JavaParser(new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25)
            .setAttributeComments(false));
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private final Map<String, String> failures = new HashMap<>();
    private final Map<String, CompilationUnit> units = new TreeMap<>();
    private final Set<String> sourceTypes = new HashSet<>();
    private final TypeNames names = new TypeNames(sourceTypes);

    private final List<RawType> rawTypes = new ArrayList<>();
    private final List<RawMethod> rawMethods = new ArrayList<>();
    private final Map<Node, TypeUnit> typeByNode = new IdentityHashMap<>();
    private final Map<Node, MethodUnit> methodByNode = new IdentityHashMap<>();
    private ImplicitRoles roles;

    private StructureAnalyzer(List<SourceText> sources, List<MethodSelector> entrypoints) {
        this.sources = sources;
        this.entrypoints = entrypoints;
    }

    /**
     * @param sources 相対パスの順のソース
     * @param entrypoints 全機能の起点。起点を使わない処理では空
     */
    public static Structure analyze(List<SourceText> sources, List<MethodSelector> entrypoints) {
        return new StructureAnalyzer(sources, entrypoints).run();
    }

    private Structure run() {
        for (SourceText source : sources) {
            if (source.profile().firstInvalidLine() != null) {
                diagnostics.add(Diagnostic.warning(
                        DiagnosticKind.ENCODING_INVALID,
                        source.file().relativePath(),
                        source.profile().firstInvalidLine(),
                        "invalid UTF-8 byte sequence replaced with U+FFFD"));
            }
        }
        sources.forEach(this::parse);
        List<FileMeasure> files = sources.stream().map(this::measure).toList();
        List<TypeUnit> types = types();
        List<MethodUnit> methods = methods();
        return new Structure(
                files, methods, types, List.copyOf(diagnostics), units, methodByNode, typeByNode, names);
    }

    private void parse(SourceText source) {
        String path = source.file().relativePath();
        String failure = source.failureReason();
        if (failure == null && source.profile().maxNesting() > MAX_NESTING) {
            failure = "nesting too deep: " + source.profile().maxNesting() + " levels of brackets (limit "
                    + MAX_NESTING + ")";
        }
        if (failure == null) {
            failure = parseText(path, source.profile().text());
        }
        if (failure != null) {
            failures.put(path, failure);
        }
    }

    /** 構文解析できなければ理由を返す。 */
    private String parseText(String path, String text) {
        CompilationUnit unit;
        try {
            ParseResult<CompilationUnit> result = parser.parse(text);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                return result.getProblems().isEmpty()
                        ? "syntax error"
                        : firstLine(result.getProblems().getFirst().getVerboseMessage());
            }
            unit = result.getResult().get();
        } catch (StackOverflowError e) {
            return "nesting too deep: stack overflow while parsing";
        } catch (RuntimeException e) {
            return firstLine("parser failed: " + e);
        }
        try {
            Set<String> found = new HashSet<>();
            for (Node node : (Iterable<Node>) unit.stream()::iterator) {
                if (node instanceof TypeDeclaration<?> type) {
                    found.add(TypeNames.declaredName(type));
                }
            }
            sourceTypes.addAll(found);
        } catch (StackOverflowError e) {
            return "nesting too deep: stack overflow while walking the syntax tree";
        }
        units.put(path, unit);
        return null;
    }

    private static String firstLine(String text) {
        String line = text.lines().findFirst().orElse("").strip();
        return line.length() <= MAX_REASON ? line : line.substring(0, MAX_REASON) + "…";
    }

    private FileMeasure measure(SourceText source) {
        String path = source.file().relativePath();
        LineCounts totals = source.profile().totals();
        CompilationUnit unit = units.get(path);
        if (unit != null) {
            int typeCount = rawTypes.size();
            int methodCount = rawMethods.size();
            try {
                List<RawMethod> collected = new ArrayList<>();
                unit.getTypes().forEach(type -> collect(type, null, path, collected));
                return measure(source, collected);
            } catch (StackOverflowError e) {
                // 途中まで集めたものは残さない
                rawTypes.subList(typeCount, rawTypes.size()).clear();
                rawMethods.subList(methodCount, rawMethods.size()).clear();
                units.remove(path);
                failures.put(path, "nesting too deep: stack overflow while walking the syntax tree");
            }
        }
        String reason = failures.get(path);
        diagnostics.add(Diagnostic.warning(DiagnosticKind.PARSE_FAILED, path, null, DisplayText.quote(reason)));
        return new FileMeasure(
                path, source.file().module(), reason, totals, LineCounts.ZERO, totals, LineCounts.ZERO);
    }

    private FileMeasure measure(SourceText source, List<RawMethod> collected) {
        collected.sort(Comparator.comparing(RawMethod::start));
        LineOwnership ownership = LineOwnership.assign(
                source.profile(),
                collected.stream()
                        .map(m -> new LineOwnership.Span(m.start().line, m.endLine()))
                        .toList());
        LineCounts inMethod = LineCounts.ZERO;
        for (int i = 0; i < collected.size(); i++) {
            RawMethod m = collected.get(i);
            LineCounts lines = ownership.methods().get(i);
            inMethod = inMethod.plus(lines);
            rawMethods.add(new RawMethod(
                    m.name(),
                    m.parameterTypes(),
                    m.relativePath(),
                    m.start(),
                    m.endLine(),
                    lines,
                    m.annotations(),
                    m.kind(),
                    m.hasBody(),
                    m.isStatic(),
                    m.owner(),
                    m.node()));
        }
        LineCounts totals = source.profile().totals();
        String path = source.file().relativePath();
        if (!inMethod.plus(ownership.outsideMethod()).plus(ownership.unattributed()).equals(totals)) {
            throw new InternalException("line counts of " + path + " do not add up");
        }
        return new FileMeasure(
                path,
                source.file().module(),
                null,
                totals,
                inMethod,
                ownership.outsideMethod(),
                ownership.unattributed());
    }

    private void collect(TypeDeclaration<?> type, Node enclosing, String path, List<RawMethod> collected) {
        List<ClassOrInterfaceType> supertypes = new ArrayList<>();
        TypeUnit.Kind kind =
                switch (type) {
                    case ClassOrInterfaceDeclaration declaration -> {
                        supertypes.addAll(declaration.getExtendedTypes());
                        supertypes.addAll(declaration.getImplementedTypes());
                        yield declaration.isInterface() ? TypeUnit.Kind.INTERFACE : TypeUnit.Kind.CLASS;
                    }
                    case EnumDeclaration declaration -> {
                        supertypes.addAll(declaration.getImplementedTypes());
                        yield TypeUnit.Kind.ENUM;
                    }
                    case RecordDeclaration declaration -> {
                        supertypes.addAll(declaration.getImplementedTypes());
                        yield TypeUnit.Kind.RECORD;
                    }
                    case AnnotationDeclaration _ -> TypeUnit.Kind.ANNOTATION;
                    default ->
                        throw new InternalException("unknown type declaration "
                                + type.getClass().getSimpleName());
                };
        rawTypes.add(new RawType(
                TypeNames.declaredName(type),
                path,
                startOf(type).line,
                kind,
                annotations(type),
                supertypes.stream().map(s -> names.erasure(s, type)).toList(),
                enclosing,
                type));
        if (type instanceof EnumDeclaration declaration) {
            for (EnumConstantDeclaration constant : declaration.getEntries()) {
                if (!constant.getClassBody().isEmpty()) {
                    rawTypes.add(new RawType(
                            TypeNames.constantBodyName(constant),
                            path,
                            startOf(constant).line,
                            TypeUnit.Kind.ENUM_CONSTANT_BODY,
                            annotations(constant),
                            List.of(TypeNames.declaredName(type)),
                            type,
                            constant));
                    collectMembers(constant.getClassBody(), constant, path, collected);
                }
            }
        }
        collectMembers(type.getMembers(), type, path, collected);
    }

    private void collectMembers(
            NodeList<BodyDeclaration<?>> members, Node owner, String path, List<RawMethod> collected) {
        for (BodyDeclaration<?> member : members) {
            switch (member) {
                case TypeDeclaration<?> nested -> collect(nested, owner, path, collected);
                case MethodDeclaration m ->
                    collected.add(raw(
                            m,
                            m.getNameAsString(),
                            parameterTypes(m.getParameters(), m),
                            path,
                            MethodUnit.Kind.METHOD,
                            m.getBody().isPresent(),
                            m.isStatic(),
                            owner));
                case ConstructorDeclaration c ->
                    collected.add(raw(
                            c,
                            MethodSignature.CONSTRUCTOR,
                            parameterTypes(c.getParameters(), c),
                            path,
                            MethodUnit.Kind.CONSTRUCTOR,
                            true,
                            false,
                            owner));
                case CompactConstructorDeclaration c ->
                    collected.add(raw(
                            c,
                            MethodSignature.CONSTRUCTOR,
                            parameterTypes(((RecordDeclaration) owner).getParameters(), owner),
                            path,
                            MethodUnit.Kind.COMPACT_CONSTRUCTOR,
                            true,
                            false,
                            owner));
                case AnnotationMemberDeclaration a ->
                    collected.add(raw(
                            a,
                            a.getNameAsString(),
                            List.of(),
                            path,
                            MethodUnit.Kind.ANNOTATION_ELEMENT,
                            false,
                            false,
                            owner));
                default -> {
                    // フィールドと初期化ブロックはメソッド外。その中のラムダ式や無名クラスもメソッドとしない
                }
            }
        }
    }

    private RawMethod raw(
            BodyDeclaration<?> node,
            String name,
            List<String> parameterTypes,
            String path,
            MethodUnit.Kind kind,
            boolean hasBody,
            boolean isStatic,
            Node owner) {
        int endLine = node.getEnd().orElseThrow().line;
        return new RawMethod(
                name,
                parameterTypes,
                path,
                startOf(node),
                endLine,
                LineCounts.ZERO,
                annotations(node),
                kind,
                hasBody,
                isStatic,
                owner,
                node);
    }

    private List<String> parameterTypes(List<Parameter> parameters, Node context) {
        return parameterTypes(names, parameters, context);
    }

    /** 引数（か record の成分）の型の、型引数を消した名前。 */
    public static List<String> parameterTypes(TypeNames names, List<Parameter> parameters, Node context) {
        return parameters.stream()
                .map(p -> names.erasure(p.getType(), context) + (p.isVarArgs() ? "[]" : ""))
                .toList();
    }

    private List<String> annotations(NodeWithAnnotations<?> node) {
        return node.getAnnotations().stream()
                .map(a -> names.resolve(a.getNameAsString(), (Node) node))
                .toList();
    }

    private static Position startOf(Node node) {
        return node.getBegin().orElseThrow();
    }

    /** 同じ名前の型を区別して確定する。ファイルの順に集めてあるので、先に出たものが名前を持つ。 */
    private List<TypeUnit> types() {
        Map<String, List<String>> sourceAnnotations = new HashMap<>();
        for (RawType type : rawTypes) {
            if (type.kind() == TypeUnit.Kind.ANNOTATION) {
                sourceAnnotations.put(type.declaredName(), type.annotations());
            }
        }
        roles = new ImplicitRoles(sourceAnnotations);
        List<RawType> ordered = new ArrayList<>(rawTypes);
        ordered.sort(Comparator.comparing(RawType::relativePath).thenComparing(RawType::line));
        Set<String> used = new HashSet<>();
        Map<Node, String> uniqueNames = new IdentityHashMap<>();
        for (RawType type : ordered) {
            String unique = type.declaredName();
            if (used.contains(unique)) {
                unique = distinguished(type.declaredName(), type.relativePath(), type.line());
                diagnostics.add(Diagnostic.warning(
                        DiagnosticKind.DUPLICATE_SIGNATURE,
                        type.relativePath(),
                        type.line(),
                        "duplicate type " + DisplayText.quote(type.declaredName()) + "; distinguished as "
                                + DisplayText.quote(unique)));
            }
            if (!used.add(unique)) {
                throw new InternalException("type " + unique + " is still duplicated after distinguishing");
            }
            uniqueNames.put(type.node(), unique);
        }
        for (RawType type : ordered) {
            String enclosing = type.enclosing() == null ? null : uniqueNames.get(type.enclosing());
            typeByNode.put(
                    type.node(),
                    new TypeUnit(
                            uniqueNames.get(type.node()),
                            type.declaredName(),
                            type.relativePath(),
                            type.kind(),
                            type.annotations(),
                            type.kind() == TypeUnit.Kind.ENUM_CONSTANT_BODY
                                    ? List.of(enclosing)
                                    : type.supertypes(),
                            roles.isSpringComponent(type.annotations()),
                            enclosing,
                            type.node()));
        }
        return typeByNode.values().stream()
                .sorted(Comparator.comparing(TypeUnit::fqcn))
                .toList();
    }

    /** 型の区別の後でも重なるメソッドを区別して確定する。 */
    private List<MethodUnit> methods() {
        List<RawMethod> ordered = new ArrayList<>(rawMethods);
        ordered.sort(Comparator.comparing(RawMethod::relativePath).thenComparing(RawMethod::start));
        Map<MethodSignature, MethodUnit> units = new TreeMap<>();
        for (RawMethod m : ordered) {
            TypeUnit owner = typeByNode.get(m.owner());
            MethodSignature signature = MethodSignature.of(owner.fqcn(), m.name(), m.parameterTypes());
            boolean distinguished = !owner.fqcn().equals(owner.declaredName());
            if (units.containsKey(signature)) {
                String type = distinguished(owner.fqcn(), m.relativePath(), m.start().line);
                diagnostics.add(Diagnostic.warning(
                        DiagnosticKind.DUPLICATE_SIGNATURE,
                        m.relativePath(),
                        m.start().line,
                        "duplicate method signature " + DisplayText.quote(signature.text()) + "; distinguished with "
                                + DisplayText.quote(type)));
                signature = MethodSignature.of(type, m.name(), m.parameterTypes());
                distinguished = true;
            }
            MethodUnit unit = new MethodUnit(
                    signature,
                    m.relativePath(),
                    m.start().line,
                    m.endLine(),
                    m.inMethod(),
                    m.annotations(),
                    role(m, owner, signature, distinguished),
                    m.kind(),
                    m.hasBody(),
                    m.isStatic(),
                    distinguished,
                    m.node());
            if (units.put(signature, unit) != null) {
                throw new InternalException("method " + signature + " is still duplicated after distinguishing");
            }
            methodByNode.put(m.node(), unit);
        }
        return List.copyOf(units.values());
    }

    private ImplicitRole role(RawMethod m, TypeUnit owner, MethodSignature signature, boolean distinguished) {
        if (!distinguished && entrypoints.stream().anyMatch(selector -> selector.matches(signature))) {
            return ImplicitRole.ENTRY_POINT;
        }
        return roles.roleOf(
                m.node(), m.kind(), m.annotations(), m.parameterTypes().size(), owner.isSpringComponent());
    }

    /** シグネチャは空白を持てないので、パスの空白は %XX にする。 */
    private static String distinguished(String name, String relativePath, int line) {
        StringBuilder text = new StringBuilder(name).append('@');
        relativePath.codePoints().forEach(c -> {
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                for (byte b : Character.toString(c).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
                    text.append(String.format("%%%02X", b));
                }
            } else {
                text.appendCodePoint(c);
            }
        });
        return text.append(':').append(line).toString();
    }
}
