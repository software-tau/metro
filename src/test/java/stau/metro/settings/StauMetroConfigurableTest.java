package stau.metro.settings;

import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.core.PrebuiltMetricProfile;

import javax.swing.*;
import java.util.Map;

public class StauMetroConfigurableTest extends BasePlatformTestCase {

    private StauMetroConfig config;
    private PluginLanguage saved;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        saved = config.getLanguage();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            config.setLanguage(saved);
        } finally {
            super.tearDown();
        }
    }

    @SuppressWarnings("unchecked")
    public void testLanguagesAreShownByName() {
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final ComboBox<PluginLanguage> combo =
                    UIUtil.findComponentOfType(configurable.createComponent(), ComboBox.class);
            assertNotNull(combo);
            final JList<PluginLanguage> list = new JList<>(PluginLanguage.values());
            final Map<PluginLanguage, String> expected = Map.of(PluginLanguage.AUTO, "Automatic (IDE language)",
                    PluginLanguage.EN, "English", PluginLanguage.ES, "Español");
            for (PluginLanguage language : PluginLanguage.values()) {
                final JLabel label = (JLabel) combo.getRenderer()
                        .getListCellRendererComponent(list, language, language.ordinal(), false, false);
                assertEquals(expected.get(language), label.getText());
            }
        } finally {
            configurable.disposeUIResources();
        }
    }

    public void testTheGeneratedCodeOptionIsApplied() {
        final boolean savedGenerated = config.isIncludeGeneratedCode();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setIncludeGeneratedCode(false);
            final JCheckBox box = UIUtil.findComponentOfType(configurable.createComponent(), JCheckBox.class);
            assertNotNull(box);
            assertEquals("Measure generated code", box.getText());
            configurable.reset();
            assertFalse(box.isSelected());
            assertFalse(configurable.isModified());

            box.setSelected(true);
            assertTrue(configurable.isModified());
            configurable.apply();

            assertTrue(config.isIncludeGeneratedCode());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setIncludeGeneratedCode(savedGenerated);
        }
    }

    public void testApplyChangesThePluginLanguageWithoutRestart() {
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            configurable.createComponent();
            configurable.reset();
            assertFalse(configurable.isModified());
            assertEquals("Complexity metrics", PrebuiltMetricProfile.nameFor("complexity"));

            configurable.selectLanguage(PluginLanguage.ES);
            assertTrue(configurable.isModified());
            configurable.apply();

            assertEquals(PluginLanguage.ES, config.getLanguage());
            assertFalse(configurable.isModified());
            assertEquals("Métricas de complejidad", PrebuiltMetricProfile.nameFor("complexity"));
            assertEquals("Todas las métricas", MetroBundle.message("ui.tree.root"));
        } finally {
            configurable.disposeUIResources();
        }
    }
}
