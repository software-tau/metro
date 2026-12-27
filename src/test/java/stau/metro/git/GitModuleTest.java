package stau.metro.git;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import kotlin.Unit;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.scope.ChangedFilesProvider;
import stau.metro.sharing.RepositoryProvider;

import java.util.ArrayList;
import java.util.List;

/// The Git part of the plugin loads as a content module of its own when the IDE has the Git plugin.
public class GitModuleTest extends BasePlatformTestCase {

    public void testTheGitModuleRegistersItsProviders() {
        assertEquals(List.of("stau.metro.git.xml: " + GitChangedFilesProvider.class.getName()),
                registered(ChangedFilesProvider.EP_NAME));
        assertEquals(List.of("stau.metro.git.xml: " + GitCommitCountProvider.class.getName()),
                registered(CommitCountProvider.EP_NAME));
        assertEquals(List.of("stau.metro.git.xml: " + GitRepositoryProvider.class.getName()),
                registered(RepositoryProvider.EP_NAME));
    }

    private static <T> List<String> registered(ExtensionPointName<T> point) {
        final List<String> registered = new ArrayList<>();
        point.processWithPluginDescriptor((provider, descriptor) -> {
            registered.add(((IdeaPluginDescriptor) descriptor).getDescriptorPath() + ": "
                    + provider.getClass().getName());
            return Unit.INSTANCE;
        });
        return registered;
    }
}
