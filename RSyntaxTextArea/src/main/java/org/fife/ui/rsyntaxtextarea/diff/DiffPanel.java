/*
 * This library is distributed under a modified BSD license.  See the included
 * LICENSE file for details.
 */
package org.fife.ui.rsyntaxtextarea.diff;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingWorker;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;


/**
 * Read-only, side-by-side syntax comparison. Construct and use on the Swing
 * event dispatch thread. Listen for changes to the "comparing" property
 * to read results or a failure after background computation.
 */
public class DiffPanel extends JPanel {

	private static final DiffAlgorithm DEFAULT_ALGORITHM = new MyersDiffAlgorithm();
	private static final Color INSERTED = new Color(0x5545c685, true);
	private static final Color DELETED = new Color(0x55ed5353, true);
	private static final Color CHANGED = new Color(0x55ffbf00, true);
	private static final Color ACTIVE = new Color(0x483e83eb, true);

	private final Side left = new Side();
	private final Side right = new Side();
	private final JButton previous = new JButton("Previous");
	private final JButton next = new JButton("Next");
	private final JLabel status = new JLabel("Select two texts");
	private DiffAlgorithm algorithm = DEFAULT_ALGORITHM;
	private SwingWorker<List<Difference>, Void> worker;
	private List<Difference> differences = List.of();
	private int current = -1;
	private boolean syncing;
	private Throwable failure;


	/**
	 * Creates an empty comparison using {@link MyersDiffAlgorithm}.
	 * When both panes use XML syntax, the default comparison prefers
	 * whole elements for otherwise equivalent insertions and deletions.
	 */
	public DiffPanel() {
		super(new BorderLayout());
		JPanel navigation = new JPanel(new FlowLayout(FlowLayout.LEADING));
		previous.addActionListener(e -> selectDifference(current - 1));
		next.addActionListener(e -> selectDifference(current + 1));
		previous.setEnabled(false);
		next.setEnabled(false);
		navigation.add(previous);
		navigation.add(next);
		navigation.add(status);
		JCheckBox whitespace = new JCheckBox("Show whitespace");
		whitespace.addItemListener(e -> {
			left.area.setWhitespaceVisible(whitespace.isSelected());
			right.area.setWhitespaceVisible(whitespace.isSelected());
		});
		navigation.add(whitespace);
		add(navigation, BorderLayout.NORTH);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
		split.setResizeWeight(0.5);
		add(split);
		left.scroll.getVerticalScrollBar().addAdjustmentListener(e -> sync(left, right));
		right.scroll.getVerticalScrollBar().addAdjustmentListener(e -> sync(right, left));
	}


	/**
	 * Replaces the comparison strategy and recomputes any current comparison.
	 * The panel displays the supplied strategy's ranges without adjustment.
	 *
	 * @param algorithm Line comparison strategy.
	 */
	public void setDiffAlgorithm(DiffAlgorithm algorithm) {
		this.algorithm = Objects.requireNonNull(algorithm);
		refresh();
	}


	/**
	 * Sets both inputs and compares them in a single update.
	 *
	 * @param original Original text.
	 * @param originalStyle Original syntax style.
	 * @param originalTitle Original heading.
	 * @param revised Revised text.
	 * @param revisedStyle Revised syntax style.
	 * @param revisedTitle Revised heading.
	 */
	public void setLeftAndRight(String original, String originalStyle, String originalTitle,
			String revised, String revisedStyle, String revisedTitle) {
		left.setContent(original, originalStyle, originalTitle);
		right.setContent(revised, revisedStyle, revisedTitle);
		refresh();
	}


	/**
	 * Replaces the original text and compares if both sides are available.
	 *
	 * @param text Original text.
	 * @param style Syntax style.
	 * @param title Heading.
	 */
	public void setLeft(String text, String style, String title) {
		left.setContent(text, style, title);
		refresh();
	}


	/**
	 * Replaces the revised text and compares if both sides are available.
	 *
	 * @param text Revised text.
	 * @param style Syntax style.
	 * @param title Heading.
	 */
	public void setRight(String text, String style, String title) {
		right.setContent(text, style, title);
		refresh();
	}


	/**
	 * Returns whether a comparison is pending.
	 *
	 * @return Whether the panel is comparing.
	 */
	public boolean isComparing() {
		return worker != null;
	}


	/**
	 * Returns the last failure, cleared when starting a comparison.
	 *
	 * @return The failure or null.
	 */
	public Throwable getFailure() {
		return failure;
	}


	/**
	 * Returns the most recent changes, empty while computing.
	 *
	 * @return Immutable list of changes.
	 */
	public List<Difference> getDifferences() {
		return differences;
	}


	/**
	 * Navigates to a change in both panes.
	 *
	 * @param index Zero-based index in the current result.
	 */
	public void selectDifference(int index) {
		Difference change = differences.get(index);
		current = index;
		previous.setEnabled(index > 0);
		next.setEnabled(index + 1 < differences.size());
		status.setText((index + 1) + " / " + differences.size());
		syncing = true;
		try {
			left.reveal(change.getLeftStart());
			right.reveal(change.getRightStart());
		} finally {
			syncing = false;
		}
	}


	private void refresh() {
		boolean pending = isComparing();
		SwingWorker<?, ?> old = worker;
		worker = null;
		if (old != null) {
			old.cancel(true);
		}
		failure = null;
		differences = List.of();
		current = -1;
		previous.setEnabled(false);
		next.setEnabled(false);
		left.clearHighlights();
		right.clearHighlights();
		List<String> a = left.lines;
		List<String> b = right.lines;
		if (a == null || b == null) {
			return;
		}
		DiffAlgorithm strategy = algorithm;
		boolean alignXml = strategy == DEFAULT_ALGORITHM &&
			SyntaxConstants.SYNTAX_STYLE_XML.equals(left.area.getSyntaxEditingStyle()) &&
			SyntaxConstants.SYNTAX_STYLE_XML.equals(right.area.getSyntaxEditingStyle());
		status.setText("Comparing…");
		worker = new SwingWorker<>() {
			@Override
			protected List<Difference> doInBackground() {
				List<Difference> result = List.copyOf(strategy.compare(a, b));
				if (alignXml) {
					result = XmlDiffAlignment.align(a, b, result);
				}
				validateRanges(result, a.size(), b.size());
				return result;
			}

			@Override
			protected void done() {
				if (worker != this) {
					return;
				}
				try {
					display(get());
				} catch (ExecutionException e) {
					failure = e.getCause();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					failure = e;
				}
				if (failure != null) {
					status.setText("Comparison failed");
				}
				worker = null;
				DiffPanel.this.firePropertyChange("comparing", true, false);
			}
		};
		worker.execute();
		firePropertyChange("comparing", pending, true);
	}


	private static void validateRanges(List<Difference> result, int a, int b) {
		int x = 0;
		int y = 0;
		for (Difference d : result) {
			if (d.getLeftStart() < x || d.getLeftStart() - x != d.getRightStart() - y ||
					d.getLeftEnd() > a || d.getRightEnd() > b) {
				throw new IllegalArgumentException("Invalid difference sequence");
			}
			x = d.getLeftEnd();
			y = d.getRightEnd();
		}
		if (a - x != b - y) {
			throw new IllegalArgumentException("Unpaired trailing lines");
		}
	}


	private void display(List<Difference> result) {
		differences = result;
		for (Difference d : result) {
			boolean replacement = d.getLeftStart() < d.getLeftEnd() && d.getRightStart() < d.getRightEnd();
			left.highlight(d.getLeftStart(), d.getLeftEnd(), replacement ? CHANGED : DELETED);
			right.highlight(d.getRightStart(), d.getRightEnd(), replacement ? CHANGED : INSERTED);
			if (d.getLeftEnd() - d.getLeftStart() == 1 && d.getRightEnd() - d.getRightStart() == 1) {
				highlightReplacement(d.getLeftStart(), d.getRightStart());
			}
		}
		if (result.isEmpty()) {
			status.setText("No differences");
		}
		else {
			selectDifference(0);
		}
	}


	// Emphasize the differing span without splitting a surrogate pair.
	private void highlightReplacement(int x, int y) {
		String a = left.lines.get(x);
		String b = right.lines.get(y);
		int start = 0;
		while (start < a.length() && start < b.length() && a.codePointAt(start) == b.codePointAt(start)) {
			start += Character.charCount(a.codePointAt(start));
		}
		int endA = a.length();
		int endB = b.length();
		while (endA > start && endB > start && a.codePointBefore(endA) == b.codePointBefore(endB)) {
			int length = Character.charCount(a.codePointBefore(endA));
			endA -= length;
			endB -= length;
		}
		left.emphasize(x, start, endA, DELETED);
		right.emphasize(y, start, endB, INSERTED);
	}


	private void sync(Side source, Side target) {
		if (syncing || isComparing()) {
			return;
		}
		syncing = true;
		try {
			double line = source.scroll.getVerticalScrollBar().getValue() / (double)source.area.getLineHeight();
			double mapped = mapLine(line, source == left);
			target.scroll.getVerticalScrollBar().setValue((int)Math.round(mapped * target.area.getLineHeight()));
		} finally {
			syncing = false;
		}
	}


	// Interpolate inside replacements and preserve the offset in unchanged runs.
	double mapLine(double line, boolean fromLeft) {
		int delta = 0;
		for (Difference d : differences) {
			int start = fromLeft ? d.getLeftStart() : d.getRightStart();
			int end = fromLeft ? d.getLeftEnd() : d.getRightEnd();
			if (line < start) {
				break;
			}
			int otherStart = fromLeft ? d.getRightStart() : d.getLeftStart();
			int otherEnd = fromLeft ? d.getRightEnd() : d.getLeftEnd();
			if (line < end) {
				return otherStart + (line - start) * (otherEnd - otherStart) / (end - start);
			}
			delta = otherEnd - end;
		}
		return line + delta;
	}


	private static final class Side extends JPanel {

		private final JLabel heading = new JLabel();
		private final RSyntaxTextArea area = new RSyntaxTextArea();
		private final RTextScrollPane scroll = new RTextScrollPane(area);
		private List<String> lines;
		private Object marker;


		Side() {
			super(new BorderLayout());
			area.setEditable(false);
			area.setHighlightCurrentLine(false);
			heading.setLabelFor(area);
			add(heading, BorderLayout.NORTH);
			add(scroll);
		}


		void setContent(String text, String style, String title) {
			String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
			lines = normalized.isEmpty() ? List.of() : List.of(normalized.split("\n", -1));
			heading.setText(title);
			area.setSyntaxEditingStyle(style);
			area.setText(normalized);
			area.discardAllEdits();
			area.setCaretPosition(0);
		}


		void highlight(int start, int end, Color color) {
			try {
				for (int i = start; i < end; i++) {
					area.addLineHighlight(i, color);
				}
			} catch (BadLocationException e) {
				throw new IllegalStateException(e);
			}
		}


		void emphasize(int line, int start, int end, Color color) {
			if (start < end) {
				try {
					int base = area.getLineStartOffset(line);
					area.getHighlighter().addHighlight(base + start, base + end,
						new DefaultHighlighter.DefaultHighlightPainter(color));
				} catch (BadLocationException e) {
					throw new IllegalStateException(e);
				}
			}
		}


		void clearHighlights() {
			area.getHighlighter().removeAllHighlights();
			area.removeAllLineHighlights();
			marker = null;
		}


		void reveal(int line) {
			if (marker != null) {
				area.removeLineHighlight(marker);
			}
			try {
				marker = area.addLineHighlight(Math.min(line, area.getLineCount() - 1), ACTIVE);
			} catch (BadLocationException e) {
				throw new IllegalStateException(e);
			}
			int height = area.getLineHeight();
			int context = Math.min(3 * height, scroll.getViewport().getHeight() / 3);
			scroll.getVerticalScrollBar().setValue(line * height - context);
		}
	}

}
