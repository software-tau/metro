package stau.metro.ui.help;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleHyperlink;
import javax.accessibility.AccessibleText;
import javax.swing.JEditorPane;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Element;
import javax.swing.text.ElementIterator;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import javax.swing.text.Position;
import javax.swing.text.StyledDocument;
import javax.swing.text.View;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// The pane of a help text ([HelpPane] shows it there), whose links also work with the keyboard and with a screen
/// reader. Tab and Shift+Tab go from link to link, as in Quick Documentation; after the last one, or before the first,
/// they leave the pane, so that the keyboard is not caught in it. Enter and Space follow the link the caret is at, which
/// has a frame while the pane has the focus.
///
/// The keys and the accessible links of Swing follow only the links with a URL, and a link to another metric
/// (`metric:class.dependencies`) has none.
public final class HelpEditorPane extends JEditorPane {

    private static final Logger LOG = Logger.getInstance(HelpEditorPane.class);
    private static final Highlighter.HighlightPainter LINK_FRAME = new LinkFramePainter();

    private @Nullable Object linkFrame;

    public HelpEditorPane() {
        onKeys(this::nextLink, this::goTo, "TAB");
        onKeys(this::previousLink, this::goTo, "shift TAB");
        onKeys(this::linkAtCaret, this::follow, "ENTER", "SPACE");
        addCaretListener(event -> frameLinkAtCaret());
        addFocusListener(new FocusListener() {
            @Override
            public void focusGained(final FocusEvent event) {
                repaint();
            }

            @Override
            public void focusLost(final FocusEvent event) {
                repaint();
            }
        });
    }

    private void onKeys(final Supplier<@Nullable Element> link, final Consumer<Element> action,
                        @NonNls final String... keys) {
        new LinkAction(link, action).registerCustomShortcutSet(CustomShortcutSet.fromString(keys), this);
    }

    private List<Element> links() {
        final List<Element> links = new ArrayList<>();
        final ElementIterator elements = new ElementIterator(getDocument());
        for (Element element = elements.next(); element != null; element = elements.next()) {
            if (element.isLeaf() && target(element) != null) {
                links.add(element);
            }
        }
        return links;
    }

    private static @Nullable @NonNls String target(final Element element) {
        return element.getAttributes().getAttribute(HTML.Tag.A) instanceof AttributeSet anchor
                && anchor.getAttribute(HTML.Attribute.HREF) instanceof String target ? target : null;
    }

    // None while text is selected: the end of the selection may be in a link
    private @Nullable Element linkAtCaret() {
        final int caret = getCaretPosition();
        return caret != getCaret().getMark() ? null : links().stream()
                .filter(link -> link.getStartOffset() <= caret && caret < link.getEndOffset())
                .findFirst().orElse(null);
    }

    private @Nullable Element nextLink() {
        return links().stream().filter(link -> link.getStartOffset() > getCaretPosition()).findFirst().orElse(null);
    }

    private @Nullable Element previousLink() {
        return links().stream().filter(link -> link.getEndOffset() <= getCaretPosition())
                .reduce((first, second) -> second).orElse(null);
    }

    // The pane scrolls to its caret
    private void goTo(final Element link) {
        setCaretPosition(link.getStartOffset());
    }

    // As a click on the link does; whoever follows it takes a link without a URL by its target
    private void follow(final Element link) {
        fireHyperlinkUpdate(new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, target(link), link));
    }

    private void frameLinkAtCaret() {
        if (linkFrame != null) {
            getHighlighter().removeHighlight(linkFrame);
            linkFrame = null;
        }
        final Element link = linkAtCaret();
        if (link != null) {
            try {
                linkFrame = getHighlighter().addHighlight(link.getStartOffset(), link.getEndOffset(), LINK_FRAME);
            } catch (BadLocationException e) {
                LOG.warn("No frame for the link at " + link.getStartOffset(), e);
            }
        }
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (!(getEditorKit() instanceof HTMLEditorKit)) {
            return super.getAccessibleContext();
        }
        if (!(accessibleContext instanceof AccessibleHelp)) {
            accessibleContext = new AccessibleHelp();
        }
        return accessibleContext;
    }

    private final class AccessibleHelp extends AccessibleJEditorPaneHTML {

        @Override
        public AccessibleText getAccessibleText() {
            return new AccessibleLinks();
        }
    }

    private final class AccessibleLinks extends JEditorPaneAccessibleHypertextSupport {

        @Override
        public AccessibleHyperlink getLink(final int index) {
            final AccessibleHyperlink link = super.getLink(index);
            return link == null ? null : new AccessibleLink(
                    ((StyledDocument) getDocument()).getCharacterElement(link.getStartIndex()));
        }

        private final class AccessibleLink extends HTMLLink {

            private final Element link;

            AccessibleLink(final Element link) {
                super(link);
                this.link = link;
            }

            @Override
            public Object getAccessibleActionObject(final int action) {
                return action == 0 && isValid() ? target(link) : null;
            }

            @Override
            public boolean doAccessibleAction(final int action) {
                if (getAccessibleActionObject(action) == null) {
                    return false;
                }
                follow(link);
                return true;
            }
        }
    }

    /// Does something with a link of the pane; disabled when there is no such link, and then its keys do what they do
    /// in any other component of the window.
    private static final class LinkAction extends DumbAwareAction {

        private final Supplier<@Nullable Element> link;
        private final Consumer<Element> action;

        LinkAction(final Supplier<@Nullable Element> link, final Consumer<Element> action) {
            this.link = link;
            this.action = action;
            // the profiles dialog is modal
            setEnabledInModalContext(true);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull final AnActionEvent event) {
            event.getPresentation().setEnabled(link.get() != null);
        }

        @Override
        public void actionPerformed(@NotNull final AnActionEvent event) {
            final Element target = link.get();
            if (target != null) {
                action.accept(target);
            }
        }
    }

    /// The frame of the link the caret is at, around each of its lines, while its pane has the focus.
    private static final class LinkFramePainter extends DefaultHighlighter.DefaultHighlightPainter {

        LinkFramePainter() {
            super(null);
        }

        @Override
        public Shape paintLayer(final Graphics g, final int start, final int end, final Shape bounds,
                                final JTextComponent pane, final View view) {
            try {
                final Rectangle line = view.modelToView(start, Position.Bias.Forward, end, Position.Bias.Backward, bounds)
                        .getBounds();
                // Not over the first letter
                line.grow(1, 0);
                if (pane.isFocusOwner()) {
                    g.setColor(JBUI.CurrentTheme.Link.FOCUSED_BORDER_COLOR);
                    g.drawRect(line.x, line.y, line.width - 1, line.height - 1);
                }
                return line;
            } catch (BadLocationException e) {
                return bounds;
            }
        }
    }
}
