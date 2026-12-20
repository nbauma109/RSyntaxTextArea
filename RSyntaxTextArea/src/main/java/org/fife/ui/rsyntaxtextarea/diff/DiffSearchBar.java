/*
 * This library is distributed under a modified BSD license.  See the included
 * LICENSE file for details.
 */
package org.fife.ui.rsyntaxtextarea.diff;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.SearchContext;
import org.fife.ui.rtextarea.SearchEngine;
import org.fife.ui.rtextarea.SearchResult;


/**
 * Find controls for one read-only diff pane. Searches the unmodified source.
 */
final class DiffSearchBar extends JPanel {

	private final RSyntaxTextArea area;
	private final JTextField query = new JTextField(12);
	private final JLabel result = new JLabel();


	DiffSearchBar(RSyntaxTextArea area) {
		super(new BorderLayout(5, 0));
		this.area = area;
		JLabel label = new JLabel("Find");
		label.setLabelFor(query);
		add(label, BorderLayout.LINE_START);
		add(query);
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 3, 0));
		actions.add(result);
		actions.add(button("↑", "Previous match", false));
		actions.add(button("↓", "Next match", true));
		add(actions, BorderLayout.LINE_END);

		int menu = RSyntaxTextArea.isOSX() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
		bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_F, menu), () -> {
			String selection = area.getSelectedText();
			if (selection != null && selection.indexOf('\n') < 0) {
				query.setText(selection);
			}
			query.requestFocusInWindow();
			query.selectAll();
		});
		query.addActionListener(e -> find(true));
		bind(query, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), () -> find(false));
		bind(query, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), () -> {
			clear();
			area.requestFocusInWindow();
		});
		query.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				reset();
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				reset();
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				reset();
			}
		});
	}


	private static void bind(JComponent component, KeyStroke key, Runnable action) {
		component.getInputMap().put(key, key);
		component.getActionMap().put(key, new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				action.run();
			}
		});
	}


	private JButton button(String text, String description, boolean forward) {
		JButton button = new JButton(text);
		button.setToolTipText(description);
		button.getAccessibleContext().setAccessibleName(description);
		button.addActionListener(e -> find(forward));
		return button;
	}


	void clear() {
		query.setText("");
	}


	private void reset() {
		area.clearMarkAllHighlights();
		result.setText("");
	}


	private void find(boolean forward) {
		String text = query.getText();
		if (text.isEmpty()) {
			return;
		}
		SearchContext context = new SearchContext(text);
		context.setSearchForward(forward);
		SearchResult match = SearchEngine.find(area, context);
		if (!match.wasFound() && match.getMarkedCount() > 0) {
			// Start at the exclusive end when wrapping backwards, including the last character.
			area.setCaretPosition(forward ? 0 : area.getDocument().getLength());
			match = SearchEngine.find(area, context);
		}
		result.setText(match.wasFound() ? Integer.toString(match.getMarkedCount()) : "No match");
	}
}
