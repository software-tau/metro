package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.InlayHintsProviderExtensionBean;
import com.intellij.codeInsight.hints.declarative.InlayProviderOption;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.messages.MessageBusConnection;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileSelectionListener;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// How the editor support is plugged in: the hint providers of Java and Kotlin with the options of [HintOption], the
/// inspection without a language, the profiles the editor reads ([ProfileLimits]) and the event that refreshes the
/// editor when another profile is selected.
public class EditorRegistrationTest extends MetricTestCase {

    public void testAHintProviderForJavaAndOneForKotlin() {
        assertProvider("JAVA", "stau.metro.java");
        assertProvider("kotlin", "stau.metro.kotlin");
    }

    private static void assertProvider(String language, String providerId) {
        final List<InlayHintsProviderExtensionBean> beans = InlayHintsProviderExtensionBean.Companion.getEP()
                .getExtensionList().stream()
                .filter(bean -> providerId.equals(bean.getProviderId()))
                .toList();
        assertEquals(providerId, 1, beans.size());
        final InlayHintsProviderExtensionBean bean = beans.get(0);
        assertEquals(language, bean.getLanguage());
        assertEquals(MetricsInlayHintsProvider.class.getName(), bean.getImplementationClass());
        assertTrue(bean.isEnabledByDefault());
        assertFalse(bean.getProviderName().isBlank());
        final List<String> ids = new ArrayList<>();
        for (final InlayProviderOption option : bean.getOptions()) {
            final HintOption hintOption = Arrays.stream(HintOption.values())
                    .filter(each -> each.id().equals(option.getOptionId()))
                    .findFirst()
                    .orElseThrow();
            assertEquals(option.getOptionId(), hintOption.isEnabledByDefault(), option.getEnabledByDefault());
            assertFalse(option.getName(bean).isBlank());
            assertFalse(option.getDescription(bean).isBlank());
            ids.add(option.getOptionId());
        }
        assertEquals(Arrays.stream(HintOption.values()).map(HintOption::id).toList(), ids);
    }

    public void testTheHintsShowOnlyLocalMetrics() {
        for (final HintOption option : HintOption.values()) {
            for (final String id : option.metricIds()) {
                assertTrue(id, LocalMetrics.isLocal(id));
            }
        }
    }

    public void testOneInspectionForEveryLanguage() {
        final List<LocalInspectionEP> beans = LocalInspectionEP.LOCAL_INSPECTION.getExtensionList().stream()
                .filter(bean -> ThresholdInspection.SHORT_NAME.equals(bean.getShortName()))
                .toList();
        assertEquals(1, beans.size());
        final LocalInspectionEP bean = beans.get(0);
        assertEquals(ThresholdInspection.class.getName(), bean.implementationClass);
        assertTrue(bean.language == null || bean.language.isEmpty());
        assertTrue(bean.enabledByDefault);
        assertEquals("WARNING", bean.level);
        assertFalse(bean.getDisplayName().isBlank());
        assertFalse(bean.getGroupDisplayName().isBlank());
    }

    public void testProfileKeys() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile quick = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        assertEquals("prebuilt:quick-health-check", ProfileLimits.keyOf(quick));
        final MetricsProfile user = repository.createEmptyProfile(repository.generateNewProfileName("keys"));
        try {
            assertEquals(user.getName(), ProfileLimits.keyOf(user));
            Profiles.withSelected(quick, () -> {
                assertSame(quick, ProfileLimits.find(ProfileLimits.LAST_USED));
                assertSame(user, ProfileLimits.find(ProfileLimits.keyOf(user)));
                assertSame(Profiles.prebuilt("complexity"), ProfileLimits.find("prebuilt:complexity"));
                assertSame("a profile that is gone falls back to the last used one", quick,
                        ProfileLimits.find("gone"));
                assertSame(quick, ProfileLimits.find("prebuilt:gone"));
            });
        } finally {
            repository.deleteProfile(user);
        }
    }

    public void testTheInspectionChecksTheEnabledLocalMetricsWithThresholds() {
        final ProfileLimits limits = ProfileLimits.of(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        final List<String> ids = limits.enabledLocalMetricsWithLimits().stream().map(Metric::getId).toList();
        assertTrue(ids.toString(), ids.containsAll(List.of("method.cc", "method.cognitive-complexity", "method.nbd",
                "class.wmc", "class.lcom")));
        for (final String id : ids) {
            assertTrue(id, LocalMetrics.isLocal(id));
        }
        assertEquals(List.of(), ProfileLimits.of((MetricsProfile) null).enabledLocalMetricsWithLimits());
    }

    public void testSelectingAnotherProfileIsPublished() {
        final List<String> selected = new ArrayList<>();
        final MessageBusConnection connection = ApplicationManager.getApplication().getMessageBus()
                .connect(getTestRootDisposable());
        connection.subscribe(MetricsProfileRepository.PROFILE_SELECTED,
                (ProfileSelectionListener) profile -> selected.add(profile.getPrebuiltId()));
        final MetricsProfile quick = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        Profiles.withSelected(quick, () -> {
            selected.clear();
            MetricsProfileRepository.getInstance().setSelectedProfile(quick);
            assertEquals("the same profile again publishes nothing", List.of(), selected);
            MetricsProfileRepository.getInstance().setSelectedProfile(complexity);
            assertEquals(List.of("complexity"), selected);
            // the editor listens to it and restarts the highlighting of the open projects
            EditorRefresh.restartHighlighting();
        });
    }
}
