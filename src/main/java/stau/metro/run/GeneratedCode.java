package stau.metro.run;

import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.GeneratedSourcesFilter;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiReferenceExpression;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/// Whether a source file is generated code, which a run leaves out unless the settings include it
/// ([stau.metro.settings.StauMetroConfig#isIncludeGeneratedCode]). A file is generated when:
///
/// - it is under a source root that the platform marks as generated (an annotation processor output, protobuf, jOOQ,
///   OpenAPI... as the build tool import marks them: [ProjectFileIndex#isInGeneratedSources]), or a
///   [GeneratedSourcesFilter] of the platform or of a plugin says it is; or
/// - it declares at least one top-level class and every one of them is annotated with a generated annotation: one
///   of [#KNOWN_ANNOTATIONS], or any other annotation of simple name `Generated` whose retention is not `SOURCE`
///   (Lombok's, for example). A file with a hand-written class beside the generated one is measured whole, and so
///   is a file whose only generated classes are nested ones.
///
/// Both read the project index and the PSI, so they run inside a read action.
public final class GeneratedCode {

    /// The standard generated annotations, of retention `SOURCE`, which count anyway: the sources carry them.
    static final Set<String> KNOWN_ANNOTATIONS = Set.of("javax.annotation.Generated",
            "javax.annotation.processing.Generated", "jakarta.annotation.Generated");

    private static final String GENERATED = "Generated";
    private static final String[] RETENTION_ANNOTATIONS = {"java.lang.annotation.Retention",
            "kotlin.annotation.Retention"};

    private GeneratedCode() {
    }

    /// Whether the file is generated code, by its source root or by the annotations of its classes. A file without
    /// a virtual file (an in-memory one) is judged by its classes only.
    ///
    /// @param file the file to ask about; never `null`
    public static boolean isGenerated(@NotNull PsiFile file) {
        final VirtualFile virtualFile = file.getVirtualFile();
        return (virtualFile != null && isInGeneratedSources(virtualFile, file.getProject()))
                || hasOnlyGeneratedClasses(file);
    }

    private static boolean isInGeneratedSources(@NotNull VirtualFile virtualFile, @NotNull Project project) {
        return ProjectFileIndex.getInstance(project).isInGeneratedSources(virtualFile)
                || GeneratedSourcesFilter.isGeneratedSourceByAnyFilter(virtualFile, project);
    }

    // The text is looked at first: most files never name the annotation, and the classes of a file of another
    // language than Java (Kotlin light classes) cost more to build than a search in the text
    private static boolean hasOnlyGeneratedClasses(@NotNull PsiFile file) {
        if (!(file instanceof PsiClassOwner owner)
                || !StringUtil.contains(file.getViewProvider().getContents(), GENERATED)) {
            return false;
        }
        final PsiClass[] classes = owner.getClasses();
        if (classes.length == 0) {
            return false;
        }
        for (PsiClass aClass : classes) {
            if (!isAnnotatedAsGenerated(aClass)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAnnotatedAsGenerated(@NotNull PsiClass aClass) {
        final PsiModifierList modifiers = aClass.getModifierList();
        if (modifiers == null) {
            return false;
        }
        for (PsiAnnotation annotation : modifiers.getAnnotations()) {
            if (isGeneratedAnnotation(annotation)) {
                return true;
            }
        }
        return false;
    }

    // An annotation that is not resolved has no known retention, so it does not count, unless it is a known one
    private static boolean isGeneratedAnnotation(@NotNull PsiAnnotation annotation) {
        final String name = annotation.getQualifiedName();
        if (name == null || !GENERATED.equals(StringUtil.getShortName(name))) {
            return false;
        }
        if (KNOWN_ANNOTATIONS.contains(name)) {
            return true;
        }
        // a light annotation (of a Kotlin class) may have no reference to resolve
        PsiClass type = annotation.resolveAnnotationType();
        if (type == null) {
            type = JavaPsiFacade.getInstance(annotation.getProject()).findClass(name, annotation.getResolveScope());
        }
        return type != null && type.isAnnotationType() && !hasSourceRetention(type);
    }

    // Without a Retention annotation, the retention is CLASS in Java and RUNTIME in Kotlin
    private static boolean hasSourceRetention(@NotNull PsiClass annotationType) {
        final PsiAnnotation retention = AnnotationUtil.findAnnotation(annotationType, RETENTION_ANNOTATIONS);
        if (retention == null) {
            return false;
        }
        final PsiAnnotationMemberValue value =
                retention.findAttributeValue(PsiAnnotation.DEFAULT_REFERENCED_METHOD_NAME);
        if (value instanceof PsiReferenceExpression reference) {
            return "SOURCE".equals(reference.getReferenceName());
        }
        return value != null && StringUtil.getShortName(value.getText().trim()).equals("SOURCE");
    }
}
