package stau.metro.ui.file;

import com.intellij.ui.components.JBLabel;

import java.awt.Dimension;

/// A label that is cut without room for all of it, instead of pushing what is beside it out of view.
final class CutLabel extends JBLabel {

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }
}
