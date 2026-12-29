package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiNamedElement;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.MetricGroups.Row;
import stau.metro.core.ClassResponse;
import stau.metro.core.ClassResponse.Called;
import stau.metro.core.MethodGroup;
import stau.metro.core.MethodGroup.Member;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.metrics.dependency.DependencyCouplings.Coupling;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.metrics.dependency.DependencyPlaces;
import stau.metro.run.FileRowKeys;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// Writes the groups of [MetricGroups] for the reader. Reads PSI, so it needs a read action.
final class GroupRows {

    /// How many names a row tells of those that link its methods.
    private static final int MAX_NAMES = 4;

    /// The name of the constructors in the keys of the rows of Kotlin.
    private static final String CONSTRUCTOR = "<init>";

    /// The groups of a value, and what they are.
    record Told(@Nullable @Nls String summary, @NotNull List<Row> rows) {
    }

    /// The owner of some methods: a class, or a package for the functions that are in no class.
    private record Owner(String name, boolean ofPackage) {
    }

    private final Project project;
    private final PsiElement element;
    // the names of the methods of the file, as their rows have them
    private final Map<PsiElement, String> methodNames;
    private final String className;

    /// @param element the class that has the row
    GroupRows(@NotNull PsiElement element) {
        project = element.getProject();
        this.element = element;
        methodNames = FileRowKeys.of(element.getContainingFile(), MetricLevel.METHOD);
        className = Stream.of(MetricLevel.CLASS, MetricLevel.INTERFACE)
                .map(level -> FileRowKeys.of(element.getContainingFile(), level).get(element))
                .filter(name -> name != null).findFirst().orElse("");
    }

    /// The groups of linked methods, the largest first: a row for each group, or for its method if it has only one.
    @NotNull Told of(@NotNull List<MethodGroup> groups) {
        final List<Row> rows = groups.stream()
                .sorted(Comparator.comparingInt((MethodGroup group) -> group.members().size()).reversed())
                .map(this::rowOf).toList();
        return new Told(groups.isEmpty() ? MetroBundle.message("groups.cohesion.none")
                : MetroBundle.message("groups.cohesion", groups.size(), number(groups.size())), rows);
    }

    private Row rowOf(MethodGroup group) {
        final Map<PsiElement, Integer> uses = new LinkedHashMap<>();
        group.members().forEach(member ->
                member.attributes().forEach(attribute -> uses.merge(attribute, 1, Integer::sum)));
        // a field that only one of them uses does not link it to the others
        final int users = Math.min(2, group.members().size());
        final String fields = names(uses.entrySet().stream().filter(use -> use.getValue() >= users)
                .sorted(Map.Entry.<PsiElement, Integer>comparingByValue().reversed())
                .map(use -> simpleNameOf(use.getKey())).toList());
        if (group.members().size() == 1) {
            final PsiElement method = group.members().getFirst().method();
            return Row.of(1, nameOf(method), fields.isEmpty() ? MetroBundle.message("groups.cohesion.no-field")
                    : MetroBundle.message("groups.cohesion.uses", fields), CodeLine.of(method));
        }
        final List<Row> members = group.members().stream().map(this::rowOf).toList();
        return new Row(1, MetroBundle.message("groups.methods", members.size(), number(members.size())),
                fields.isEmpty() ? MetroBundle.message("groups.cohesion.calls")
                        : MetroBundle.message("groups.cohesion.share", fields), null, members, null);
    }

    // What links the method to others of its group
    private Row rowOf(Member member) {
        final List<String> links = new ArrayList<>();
        member.attributes().forEach(attribute -> links.add(simpleNameOf(attribute)));
        member.calls().stream().filter(called -> called != member.method())
                .forEach(called -> links.add(withoutParameters(nameOf(called)) + "()"));
        return Row.of(0, nameOf(member.method()),
                links.isEmpty() ? "" : MetroBundle.message("groups.cohesion.uses", names(links)),
                CodeLine.of(member.method()));
    }

    /// The methods of the class and, by class, those that it calls: the classes with more of them first.
    @NotNull Told of(@NotNull ClassResponse response) {
        final List<Row> rows = new ArrayList<>();
        if (!response.declared().isEmpty()) {
            final List<Row> declared = response.declared().stream()
                    .map(method -> Row.of(1, nameOf(method), "", CodeLine.of(method))).toList();
            rows.add(Row.of(MetroBundle.message("groups.response.own", simpleName(className)), methods(declared.size()),
                    declared));
        }
        final Map<Owner, List<Called>> byOwner = response.called().stream().collect(Collectors.groupingBy(
                called -> new Owner(called.owner(), called.ofPackage()), LinkedHashMap::new, Collectors.toList()));
        byOwner.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<Owner, List<Called>> entry) -> entry.getValue().size())
                        .reversed().thenComparing(entry -> simpleName(entry.getKey().name()),
                                String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> rows.add(rowOf(entry.getKey(), entry.getValue())));
        return new Told(MetroBundle.message("groups.response", number(response.declared().size()),
                number(response.called().size())), rows);
    }

    private static Row rowOf(Owner owner, List<Called> called) {
        final List<Row> methods = called.stream().sorted(Comparator.comparing(Called::name, String.CASE_INSENSITIVE_ORDER))
                .map(GroupRows::rowOf).toList();
        if (owner.ofPackage()) {
            return Row.of(packageName(owner.name()), MetroBundle.message("groups.functions", methods.size(),
                    number(methods.size())), methods);
        }
        return Row.of(simpleName(owner.name()), join(packageOf(owner.name()), methods(methods.size())), methods);
    }

    private static Row rowOf(Called called) {
        final List<CodeLine> lines = CodeLine.of(called.calls());
        return lines.size() == 1 ? Row.of(1, called.name(), "", lines.getFirst())
                : new Row(1, called.name(), lines(lines.size()), null, lines.stream().map(Row::of).toList(), null);
    }

    /// The classes that the class uses, those that use it and those of both.
    @NotNull Told of(@NotNull Coupling coupling) {
        final String self = simpleName(coupling.aClass().name());
        final List<Row> rows = new ArrayList<>();
        addClasses(rows, MetroBundle.message("groups.coupling.uses", self), coupling.uses(),
                other -> linesOf(new ClassUse(coupling.aClass(), other)));
        addClasses(rows, MetroBundle.message("groups.coupling.used-by", self), coupling.usedBy(),
                other -> linesOf(new ClassUse(other, coupling.aClass())));
        addClasses(rows, MetroBundle.message("groups.coupling.both"), coupling.both(), other -> Stream.of(
                        inClass(coupling.aClass(), linesOf(new ClassUse(coupling.aClass(), other))),
                        inClass(other, linesOf(new ClassUse(other, coupling.aClass()))))
                .filter(row -> !row.rows().isEmpty()).toList());
        return new Told(null, rows);
    }

    private static void addClasses(List<Row> rows, @Nls String text, List<Node> classes,
                                   Function<Node, List<Row>> code) {
        if (!classes.isEmpty()) {
            rows.add(Row.of(text, MetroBundle.message("groups.classes", classes.size(), number(classes.size())),
                    classes.stream().sorted(Comparator.comparing(node -> simpleName(node.name()),
                                    String.CASE_INSENSITIVE_ORDER))
                            .map(node -> new Row(1, simpleName(node.name()), packageOf(node.name()), null, List.of(),
                                    () -> code.apply(node))).toList()));
        }
    }

    private static Row inClass(Node node, List<Row> lines) {
        return Row.of(MetroBundle.message("groups.coupling.in", simpleName(node.name())), "", lines);
    }

    private List<Row> linesOf(ClassUse use) {
        return CodeLine.of(DependencyPlaces.ofNamed(project, use)).stream().map(Row::of).toList();
    }

    // `add(Item)`: the name that its row has, without that of the class, which is above; that of a member of the
    // companion object, whose class is the one above, keeps the object. A constructor of Kotlin has the name of its class,
    // as where it is called and as those of Java
    private String nameOf(PsiElement method) {
        final String name = shortNameOf(method);
        return name.startsWith(CONSTRUCTOR) ? simpleName(className) + name.substring(CONSTRUCTOR.length()) : name;
    }

    private String shortNameOf(PsiElement method) {
        final String name = methodNames.get(method);
        if (name == null) {
            return CodeExcerpt.of(method);
        }
        for (final String owner : List.of(className + '.', packageOf(className) + '.')) {
            if (owner.length() > 1 && name.startsWith(owner)) {
                return name.substring(owner.length());
            }
        }
        return name;
    }

    private static String simpleNameOf(PsiElement attribute) {
        final String name = attribute instanceof PsiNamedElement named ? named.getName() : null;
        return name == null ? CodeExcerpt.of(attribute) : name;
    }

    private static String withoutParameters(String method) {
        final int parameters = method.indexOf('(');
        return parameters < 0 ? method : method.substring(0, parameters);
    }

    // The first names and how many more there are
    private static @Nls String names(List<String> names) {
        if (names.size() <= MAX_NAMES + 1) {
            return String.join(", ", names);
        }
        return MetroBundle.message("groups.more", String.join(", ", names.subList(0, MAX_NAMES)),
                number(names.size() - MAX_NAMES));
    }

    private static @Nls String join(String first, String second) {
        return first.isEmpty() ? second : first + " · " + second;
    }

    private static @Nls String methods(int count) {
        return MetroBundle.message("groups.methods", count, number(count));
    }

    private static @Nls String lines(int count) {
        return MetroBundle.message("cycle.step.lines", count, number(count));
    }

    private static String number(int number) {
        return NumberTexts.format(number, false);
    }

    private static @Nls String packageName(String name) {
        return name.isEmpty() ? MetroBundle.message("map.default.package") : name;
    }

    private static String simpleName(String qualifiedName) {
        return qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1);
    }

    private static String packageOf(String qualifiedName) {
        return qualifiedName.substring(0, Math.max(0, qualifiedName.lastIndexOf('.')));
    }
}
