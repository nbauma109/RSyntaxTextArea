/*
 * This library is distributed under a modified BSD license.  See the included
 * LICENSE file for details.
 */
package org.fife.ui.rsyntaxtextarea.diff;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;


/**
 * Tests the asynchronous panel on the Swing event dispatch thread.
 */
class DiffPanelTest {

	private static final String JAVA = SyntaxConstants.SYNTAX_STYLE_JAVA;
	private DiffPanel panel;


	@BeforeEach
	void createPanel() throws Exception {
		SwingUtilities.invokeAndWait(() -> panel = new DiffPanel());
	}


	private void compare(Runnable setup) throws Exception {
		CountDownLatch ready = new CountDownLatch(1);
		SwingUtilities.invokeAndWait(() -> {
			panel.addPropertyChangeListener("comparing", e -> {
				if (!panel.isComparing()) {
					ready.countDown();
				}
			});
			setup.run();
			assertTrue(panel.isComparing());
		});
		assertTrue(ready.await(10, TimeUnit.SECONDS));
	}


	@Test
	void navigatesChangesInOriginalCoordinates() throws Exception {
		compare(() -> {
			panel.setLeft("a\r\nb\rc", JAVA, "Original");
			assertFalse(panel.isComparing());
			panel.setRight("a\nx\ny\nb\nd", JAVA, "Revised");
		});
		SwingUtilities.invokeAndWait(() -> {
			assertNull(panel.getFailure());
			assertEquals(2, panel.getDifferences().size());
			assertEquals(3, panel.mapLine(1, true));
			assertEquals(1, panel.mapLine(2, false));
			assertEquals(2, panel.mapLine(4, false));
			panel.selectDifference(1);
			assertThrows(IndexOutOfBoundsException.class, () -> panel.selectDifference(2));
		});
	}


	@Test
	void switchesStrategyAndDiscardsSupersededWork() throws Exception {
		compare(() -> {
			panel.setLeftAndRight("A", JAVA, "Before", "a", JAVA, "After");
			panel.setDiffAlgorithm((a, b) -> {
				assertFalse(SwingUtilities.isEventDispatchThread());
				assertEquals(List.of("A"), a);
				assertEquals(List.of("a"), b);
				return List.of();
			});
		});
		SwingUtilities.invokeAndWait(() -> {
			assertNull(panel.getFailure());
			assertTrue(panel.getDifferences().isEmpty());
		});
		compare(() -> panel.setDiffAlgorithm(new MyersDiffAlgorithm()));
		SwingUtilities.invokeAndWait(() -> assertEquals(1, panel.getDifferences().size()));
	}


	@Test
	void paintsBothSourcesAndMarksWholeCodePoints() throws Exception {
		compare(() -> panel.setLeftAndRight("a😀z", JAVA, "Original", "a😁z", JAVA, "Revised"));
		SwingUtilities.invokeAndWait(() -> {
			panel.setSize(800, 400);
			List<RSyntaxTextArea> areas = new ArrayList<>();
			layoutAndCollect(panel, areas);
			assertEquals(2, areas.size());
			for (RSyntaxTextArea area : areas) {
				assertFalse(area.isEditable());
				assertEquals(JAVA, area.getSyntaxEditingStyle());
				assertTrue(area.getWidth() > 0);
				var highlights = area.getHighlighter().getHighlights();
				assertEquals(1, highlights.length);
				assertEquals(1, highlights[0].getStartOffset());
				assertEquals(3, highlights[0].getEndOffset());
			}
			BufferedImage image = new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB);
			// RSyntaxTextArea requests graphics from its parent to initialize font metrics.
			JPanel host = new JPanel() {
				@Override
				public Graphics getGraphics() {
					return image.createGraphics();
				}
			};
			host.setSize(800, 400);
			host.add(panel);
			host.addNotify();
			Graphics2D g = image.createGraphics();
			try {
				panel.paint(g);
			} finally {
				g.dispose();
				host.removeNotify();
			}
		});
	}


	private static void layoutAndCollect(Container container, List<RSyntaxTextArea> areas) {
		container.doLayout();
		for (Component child : container.getComponents()) {
			if (child instanceof RSyntaxTextArea area) {
				areas.add(area);
			}
			else if (child instanceof Container nested) {
				layoutAndCollect(nested, areas);
			}
		}
	}


	@Test
	void reportsBadProviderAndRecovers() throws Exception {
		compare(() -> {
			panel.setDiffAlgorithm((a, b) -> List.of(new Difference(0, 0, 0, 3)));
			panel.setLeftAndRight("", JAVA, "Before", " \n", JAVA, "After");
		});
		SwingUtilities.invokeAndWait(() -> assertInstanceOf(IllegalArgumentException.class, panel.getFailure()));
		compare(() -> panel.setDiffAlgorithm(new MyersDiffAlgorithm()));
		SwingUtilities.invokeAndWait(() -> {
			assertNull(panel.getFailure());
			assertEquals(2, panel.getDifferences().get(0).getRightEnd());
		});
	}

}
