package stau.metro.editor;

import com.intellij.codeInsight.hints.settings.InlayProviderSettingsModel;
import com.intellij.codeInsight.hints.settings.InlaySettingsConfigurable;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.CheckboxTree;
import com.intellij.util.ui.UIUtil;

import javax.swing.JComponent;
import javax.swing.tree.DefaultMutableTreeNode;

public class HintSettingsTest extends BasePlatformTestCase {

    // The page of the IDE opens with its tree closed, and the hints of the plugin are three levels down
    public void testTheHintsAreSelectedInThePageOfTheIde() {
        final InlaySettingsConfigurable page = new InlaySettingsConfigurable(getProject());
        final JComponent component = page.createComponent();
        assertNotNull(component);

        HintSettings.selectIn(page);

        final CheckboxTree tree = UIUtil.findComponentOfType(component, CheckboxTree.class);
        assertNotNull(tree);
        assertNotNull(tree.getSelectionPath());
        final Object selected =
                ((DefaultMutableTreeNode) tree.getSelectionPath().getLastPathComponent()).getUserObject();
        assertEquals("stau.metro.java", ((InlayProviderSettingsModel) selected).getId());
        assertTrue(tree.isVisible(tree.getSelectionPath()));
    }
}
