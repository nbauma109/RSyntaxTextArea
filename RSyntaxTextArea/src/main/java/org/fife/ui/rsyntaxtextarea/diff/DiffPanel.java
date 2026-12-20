/*
 * This library is distributed under a modified BSD license.  See the included
 * LICENSE file for details.
 */
package org.fife.ui.rsyntaxtextarea.diff;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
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
	private static final Color INSERTED = new Color(0x269453);
	private static final Color DELETED = new Color(0xd34754);
	private static final Color CHANGED = new Color(0x3984d8);

	private final Side left = new Side();
	private final Side right = new Side();
	private final Comparison split = new Comparison();
	private final Overview overview = new Overview();
	private final JButton previous = new JButton("↑ Previous");
	private final JButton next = new JButton("↓ Next");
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
			left.showWhitespace(whitespace.isSelected());
			right.showWhitespace(whitespace.isSelected());
		});
		navigation.add(whitespace);
		add(navigation, BorderLayout.NORTH);
		add(split);
		add(overview, BorderLayout.LINE_END);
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
			int column = isSingleLineReplacement(change) ?
				commonPrefix(left.lines.get(change.getLeftStart()), right.lines.get(change.getRightStart())) : 0;
			left.reveal(change.getLeftStart(), change.getLeftEnd(), column);
			right.reveal(change.getRightStart(), change.getRightEnd(), column);
			split.repaint();
			overview.repaint();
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
		split.repaint();
		overview.repaint();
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
			Color background = tint(colorFor(d), 45);
			left.highlight(d.getLeftStart(), d.getLeftEnd(), background);
			right.highlight(d.getRightStart(), d.getRightEnd(), background);
			if (isSingleLineReplacement(d)) {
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


	private static boolean isSingleLineReplacement(Difference d) {
		return d.getLeftEnd() - d.getLeftStart() == 1 && d.getRightEnd() - d.getRightStart() == 1;
	}


	private static int commonPrefix(String a, String b) {
		int start = 0;
		while (start < a.length() && start < b.length() && a.codePointAt(start) == b.codePointAt(start)) {
			start += Character.charCount(a.codePointAt(start));
		}
		return start;
	}


	// Emphasize the differing span without splitting a surrogate pair.
	private void highlightReplacement(int x, int y) {
		String a = left.lines.get(x);
		String b = right.lines.get(y);
		int start = commonPrefix(a, b);
		int endA = a.length();
		int endB = b.length();
		while (endA > start && endB > start && a.codePointBefore(endA) == b.codePointBefore(endB)) {
			int length = Character.charCount(a.codePointBefore(endA));
			endA -= length;
			endB -= length;
		}
		left.emphasize(x, start, endA, tint(DELETED, 85));
		right.emphasize(y, start, endB, tint(INSERTED, 85));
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


	private static Color tint(Color color, int alpha) {
		return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
	}


	private static Color colorFor(Difference d) {
		if (d.getLeftStart() == d.getLeftEnd()) {
			return INSERTED;
		}
		return d.getRightStart() == d.getRightEnd() ? DELETED : CHANGED;
	}


	// Draw over the native divider so it remains draggable under any look and feel.
	private final class Comparison extends JSplitPane {

		Comparison() {
			super(HORIZONTAL_SPLIT, left, right);
			setResizeWeight(0.5);
			setDividerSize(32);
		}


		@Override
		protected boolean isPaintingOrigin() {
			return true;
		}


		@Override
		protected void paintChildren(Graphics graphics) {
			super.paintChildren(graphics);
			Graphics2D g = (Graphics2D)graphics.create();
			try {
				Rectangle a = left.boundsIn(this);
				Rectangle b = right.boundsIn(this);
				int x = left.getX() + left.getWidth();
				int width = right.getX() - x;
				int top = Math.max(a.y, b.y);
				int bottom = Math.min(a.y + a.height, b.y + b.height);
				g.clipRect(a.x, top, b.x + b.width - a.x, bottom - top);
				g.setColor(getBackground());
				g.fillRect(x, top, width, bottom - top);
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				for (int i = 0; i < differences.size(); i++) {
					Difference d = differences.get(i);
					int y1 = a.y + left.y(d.getLeftStart());
					int y2 = a.y + left.y(d.getLeftEnd());
					int y3 = b.y + right.y(d.getRightStart());
					int y4 = b.y + right.y(d.getRightEnd());
					if (Math.max(y2, y4) < top || Math.min(y1, y3) > bottom) {
						continue;
					}
					Color color = colorFor(d);
					Path2D band = new Path2D.Float();
					band.moveTo(x, y1);
					band.curveTo(x + width / 2, y1, x + width / 2, y3, x + width, y3);
					band.lineTo(x + width, y4);
					band.curveTo(x + width / 2, y4, x + width / 2, y2, x, y2);
					band.closePath();
					g.setColor(tint(color, i == current ? 130 : 55));
					g.fill(band);
					g.setColor(i == current ? color.darker() : color);
					g.setStroke(new BasicStroke(i == current ? 2 : 1));
					g.draw(band);
					g.drawLine(a.x, y1, x, y1);
					g.drawLine(a.x, y2, x, y2);
					g.drawLine(x + width, y3, b.x + b.width, y3);
					g.drawLine(x + width, y4, b.x + b.width, y4);
				}
			} finally {
				g.dispose();
			}
		}
	}


	// The right margin maps the entire revised document, including zero-length deletions.
	private final class Overview extends JComponent {

		Overview() {
			setPreferredSize(new Dimension(13, 0));
			setToolTipText("Jump to a difference");
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					Rectangle bounds = right.boundsIn(Overview.this);
					for (int i = 0; i < differences.size(); i++) {
						if (marker(bounds, differences.get(i)).contains(e.getPoint())) {
							selectDifference(i);
							return;
						}
					}
				}
			});
		}


		private Rectangle marker(Rectangle bounds, Difference d) {
			double scale = bounds.height / (double)right.area.getLineCount();
			int height = Math.max(4, (int)Math.round((d.getRightEnd() - d.getRightStart()) * scale));
			int y = Math.min(bounds.height - height, (int)(d.getRightStart() * scale));
			return new Rectangle(1, bounds.y + y, getWidth() - 2, height);
		}


		@Override
		protected void paintComponent(Graphics g) {
			Rectangle bounds = right.boundsIn(this);
			for (Difference d : differences) {
				Rectangle r = marker(bounds, d);
				g.setColor(colorFor(d));
				g.fillRect(r.x, r.y, r.width, r.height);
			}
			if (current >= 0) {
				Rectangle r = marker(bounds, differences.get(current));
				g.setColor(getForeground());
				g.drawRect(r.x - 1, r.y - 1, r.width + 1, r.height + 1);
			}
		}
	}


	private final class Side extends JPanel {

		private final JLabel heading = new JLabel("", JLabel.CENTER);
		private final RSyntaxTextArea area = new RSyntaxTextArea();
		private final RTextScrollPane scroll = new RTextScrollPane(area) {
			@Override
			public void doLayout() {
				boolean wasSyncing = syncing;
				syncing = true;
				try {
					super.doLayout();
					// Face the two line-number gutters toward the divider without
					// reversing the text direction or horizontal scrolling.
					if (Side.this == left && getComponentOrientation().isLeftToRight()) {
						Rectangle gutter = getRowHeader().getBounds();
						Rectangle view = getViewport().getBounds();
						Rectangle bar = getVerticalScrollBar().getBounds();
						int x = gutter.x + bar.width;
						getVerticalScrollBar().setLocation(gutter.x, bar.y);
						getViewport().setLocation(x, view.y);
						getRowHeader().setLocation(x + view.width, gutter.y);
						getHorizontalScrollBar().setLocation(x, getHorizontalScrollBar().getY());
					}
					if (pendingStart >= 0) {
						reveal(pendingStart, pendingEnd, pendingColumn);
					}
				} finally {
					syncing = wasSyncing;
				}
			}
		};
		private List<String> lines;
		private int pendingStart = -1;
		private int pendingEnd;
		private int pendingColumn;


		Side() {
			super(new BorderLayout());
			area.setEditable(false);
			area.setHighlightCurrentLine(false);
			heading.setLabelFor(area);
			scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
			scroll.getViewport().addChangeListener(e -> split.repaint());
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
			pendingStart = -1;
		}


		void showWhitespace(boolean visible) {
			area.setWhitespaceVisible(visible);
			area.setEOLMarkersVisible(visible);
		}


		Rectangle boundsIn(JComponent target) {
			JViewport viewport = scroll.getViewport();
			return SwingUtilities.convertRectangle(scroll, viewport.getBounds(), target);
		}


		int y(int line) {
			int top = area.getInsets().top + line * area.getLineHeight();
			return Math.min(top, area.getHeight() - 1) - scroll.getViewport().getViewPosition().y;
		}


		void reveal(int start, int end, int column) {
			JViewport viewport = scroll.getViewport();
			int extent = viewport.getHeight();
			if (extent <= 0) {
				// A worker can finish before the panel has been laid out.
				pendingStart = start;
				pendingEnd = end;
				pendingColumn = column;
				return;
			}
			pendingStart = -1;
			viewport.doLayout();
			int height = area.getLineHeight();
			int block = Math.max(1, end - start) * height;
			int context = Math.max(0, (extent - block) / 2);
			int top = area.getInsets().top + start * height - context;
			scroll.getVerticalScrollBar().setValue(Math.max(0, top));
			int horizontal = 0;
			if (column > 0 && area.getWidth() > viewport.getWidth()) {
				try {
					int offset = area.getLineStartOffset(start) + column;
					var location = area.modelToView2D(offset);
					if (location != null && location.getX() >= viewport.getWidth()) {
						horizontal = (int)location.getX() - viewport.getWidth() / 3;
					}
				} catch (BadLocationException e) {
					throw new IllegalStateException(e);
				}
			}
			scroll.getHorizontalScrollBar().setValue(horizontal);
		}
	}

}
