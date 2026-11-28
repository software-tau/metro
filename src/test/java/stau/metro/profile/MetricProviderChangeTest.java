package stau.metro.profile;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.TestMetric;
import stau.metro.core.PrebuiltMetricProfile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MetricProviderChangeTest extends BasePlatformTestCase {

    private static final String NEW_METRIC_ID = TestMetric.outsideCatalog(MetricLevel.METHOD).getId();

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private MetricsProfile user;
    private Disposable providerLifetime;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        user = repository.createEmptyProfile(repository.generateNewProfileName("provider change"));
        providerLifetime = Disposer.newDisposable();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(providerLifetime);
            repository.deleteProfile(user);
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    private void registerExtraProvider() {
        MetricProvider.EXTENSION_POINT_NAME.getPoint().registerExtension(new MetricProvider() {
            @Override
            public @NotNull List<Metric> getMetrics() {
                return List.of(TestMetric.outsideCatalog(MetricLevel.METHOD));
            }

            @Override
            public @NotNull List<PrebuiltMetricProfile> getPrebuiltProfiles() {
                return List.of();
            }
        }, providerLifetime);
    }

    public void testNewProviderMetricReachesEveryProfileAndItsRemovalTakesItAway() {
        assertNull(repository.getMetric(NEW_METRIC_ID));
        final MetricInstance edited = user.getMetricInstances().get(0);
        edited.setEnabled(true);
        edited.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(42));
        final List<String> published = new ArrayList<>();
        ApplicationManager.getApplication().getMessageBus()
                .connect(getTestRootDisposable())
                .subscribe(MetricsProfileRepository.PROFILE_CHANGED, published::add);

        registerExtraProvider();

        assertNotNull(repository.getMetric(NEW_METRIC_ID));
        final MetricInstance added = user.getMetricInstance(NEW_METRIC_ID);
        assertNotNull(added);
        assertFalse(added.isEnabled());
        assertTrue(edited.isEnabled());
        assertEquals(new ThresholdSetting.Custom(42), edited.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertSame(edited, user.getMetricInstance(edited.getMetric()));
        for (MetricsProfile profile : repository.getProfiles()) {
            assertNotNull(profile.getName(), profile.getMetricInstance(NEW_METRIC_ID));
            assertTrue(profile.getName(), published.contains(profile.getName()));
        }

        published.clear();
        Disposer.dispose(providerLifetime);

        assertNull(repository.getMetric(NEW_METRIC_ID));
        for (MetricsProfile profile : repository.getProfiles()) {
            assertNull(profile.getName(), profile.getMetricInstance(NEW_METRIC_ID));
            assertTrue(profile.getName(), published.contains(profile.getName()));
        }
        assertSame(edited, user.getMetricInstance(edited.getMetric()));
        assertEquals(new ThresholdSetting.Custom(42), edited.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    private static List<String> enabledIds(MetricsProfile profile) {
        return profile.getMetricInstances().stream().filter(MetricInstance::isEnabled)
                .map(instance -> instance.getMetric().getId()).sorted().toList();
    }

    public void testPrebuiltProfilesKeepTheirEnabledMetricsAndTheNewOneStartsDisabled() {
        final Map<String, List<String>> before = new HashMap<>();
        for (MetricsProfile profile : repository.getProfiles()) {
            if (profile.isPrebuilt()) {
                before.put(profile.getPrebuiltId(), enabledIds(profile));
            }
        }
        assertFalse(before.isEmpty());

        registerExtraProvider();

        for (MetricsProfile profile : repository.getProfiles()) {
            if (profile.isPrebuilt()) {
                assertEquals(profile.getPrebuiltId(), before.get(profile.getPrebuiltId()), enabledIds(profile));
                assertFalse(profile.getPrebuiltId(), profile.getMetricInstance(NEW_METRIC_ID).isEnabled());
            }
        }

        Disposer.dispose(providerLifetime);

        for (MetricsProfile profile : repository.getProfiles()) {
            if (profile.isPrebuilt()) {
                assertEquals(profile.getPrebuiltId(), before.get(profile.getPrebuiltId()), enabledIds(profile));
            }
        }
    }

    public void testProviderComingBackFindsTheSavedSettingsOfItsMetric() throws IOException {
        registerExtraProvider();
        final MetricInstance instance = user.getMetricInstance(NEW_METRIC_ID);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(7));
        MetricsProfileRepository.persistProfile(user);

        Disposer.dispose(providerLifetime);
        assertNull(user.getMetricInstance(NEW_METRIC_ID));
        providerLifetime = Disposer.newDisposable();
        registerExtraProvider();

        final MetricInstance back = user.getMetricInstance(NEW_METRIC_ID);
        assertNotNull(back);
        assertTrue(back.isEnabled());
        assertEquals(new ThresholdSetting.Custom(7), back.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
    }

    public void testSavingWhileAProviderIsAwayKeepsItsSettings() throws IOException {
        registerExtraProvider();
        final MetricInstance instance = user.getMetricInstance(NEW_METRIC_ID);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(7));
        MetricsProfileRepository.persistProfile(user);

        Disposer.dispose(providerLifetime);
        MetricsProfileRepository.persistProfile(user);
        providerLifetime = Disposer.newDisposable();
        registerExtraProvider();

        final MetricInstance back = user.getMetricInstance(NEW_METRIC_ID);
        assertNotNull(back);
        assertTrue(back.isEnabled());
        assertEquals(new ThresholdSetting.Custom(7), back.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
    }

    public void testProviderComingBackRestoresItsSettingsWithoutReadingTheFile() throws IOException {
        registerExtraProvider();
        final MetricInstance instance = user.getMetricInstance(NEW_METRIC_ID);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(7));
        MetricsProfileRepository.persistProfile(user);

        Disposer.dispose(providerLifetime);
        FileUtil.delete(MetricsProfileRepository.profileFile(user.getName()));
        providerLifetime = Disposer.newDisposable();
        registerExtraProvider();

        final MetricInstance back = user.getMetricInstance(NEW_METRIC_ID);
        assertNotNull(back);
        assertTrue(back.isEnabled());
        assertEquals(new ThresholdSetting.Custom(7), back.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
    }
}
