# RSyntaxTextArea
![Java Build](https://github.com/bobbylight/RSyntaxTextArea/actions/workflows/gradle.yml/badge.svg)
![CodeQL](https://github.com/bobbylight/RSyntaxTextArea/actions/workflows/github-code-scanning/codeql/badge.svg)
![Maven Central](https://maven-badges.sml.io/sonatype-central/com.fifesoft/rsyntaxtextarea/badge.svg)
[![codecov](https://codecov.io/gh/bobbylight/RSyntaxTextArea/graph/badge.svg?token=6YxJwHpfCp)](https://codecov.io/gh/bobbylight/RSyntaxTextArea)

RSyntaxTextArea is a customizable, syntax highlighting text component for Java Swing applications.  Out of
the box, it supports syntax highlighting for 50+ programming languages, code folding, search and replace,
and has add-on libraries for code completion and spell checking.  Syntax highlighting for additional languages
[can be added](https://github.com/bobbylight/RSyntaxTextArea/wiki) via tools such as [JFlex](http://jflex.de).

RSyntaxTextArea is available under a [BSD 3-Clause license](https://raw.githubusercontent.com/bobbylight/RSyntaxTextArea/refs/heads/master/RSyntaxTextArea/src/main/resources/META-INF/LICENSE).
For more information, visit [http://bobbylight.github.io/RSyntaxTextArea/](http://bobbylight.github.io/RSyntaxTextArea/).

Available in the [Maven Central repository](https://central.sonatype.com/artifact/com.fifesoft/rsyntaxtextarea) (`com.fifesoft:rsyntaxtextarea:XXX`).
SNAPSHOT builds of the in-development, unreleased version are hosted on [Sonatype](https://central.sonatype.com/repository/maven-snapshots/).

Please see [the wiki](https://github.com/bobbylight/RSyntaxTextArea/wiki)
for an overview of features and a deep-dive into the code!

## Comparing text side by side

Use `org.fife.ui.rsyntaxtextarea.diff.DiffPanel` on the Swing event dispatch thread.
Each read-only pane has its own title, line numbers and syntax style. Green marks additions,
red marks deletions and blue marks replacements. The center divider connects corresponding
ranges. Horizontal edges span both panes, with a single line marking an insertion
or deletion on the empty side. Single-line replacements also
mark the differing span within each line.

Use **Previous** and **Next** or click a colored marker in the right gutter to reveal
a change in both panes. A heavier outline identifies the selected change.
Scrolling follows corresponding lines without inserting padding into the text.
Press Ctrl+F (Command+F on macOS) in either editor to open a Find bar below it.
Each bar searches its pane's original text with RSyntaxTextArea's `SearchEngine`.
Enter finds the next match and Shift+Enter finds the previous one. Escape or the
close button removes the bar and its search highlights. Wrap around and Highlight all
start on. Regular expression, Match case and Match whole word start off.

**Show whitespace** starts off. Enable it to reveal spaces, tabs and end-of-line symbols in both panes.
This display setting leaves comparison results unchanged.

**Ignore whitespace** starts on. It excludes whitespace within each line, including inside
string literals. The panel sends those lines to the comparison algorithm while keeping
the original text and line numbers on screen. Added and removed lines still count.
Clear it for a whitespace-sensitive comparison. Both controls work independently.

```java
DiffPanel panel = new DiffPanel();
panel.setLeftAndRight(before, SyntaxConstants.SYNTAX_STYLE_JAVA, "Before",
                      after, SyntaxConstants.SYNTAX_STYLE_JAVA, "After");
frame.add(panel);
```

You can also call `setLeft` and `setRight` separately. Empty and whitespace-only inputs
are valid. The panel normalizes line endings and treats a missing final newline as a change.
It compares in the background. Listen for the `comparing` property becoming false, then
check `getFailure()` and read `getDifferences()` or call `selectDifference(index)`.

The default `MyersDiffAlgorithm` minimizes line insertions and deletions using linear space.
When both panes use `SyntaxConstants.SYNTAX_STYLE_XML`, the panel prefers whole XML
elements for equally short multiline insertions and deletions. This uses the existing XML
tokenizer and preserves the original text. Custom strategies control their own boundaries.

Use the `DiffAlgorithm` functional interface to install another strategy at any time.
For example, to ignore trailing whitespace while preserving line coordinates:

```java
DiffAlgorithm exact = new MyersDiffAlgorithm();
panel.setDiffAlgorithm((left, right) -> exact.compare(
    left.stream().map(String::stripTrailing).collect(Collectors.toList()),
    right.stream().map(String::stripTrailing).collect(Collectors.toList())));
```

Providers return ordered `Difference` objects with zero-based, end-exclusive ranges
in both inputs. An empty range marks the insertion point on that side. Every gap, including
the prefix before the first change and the suffix after the last, must contain the same
number of corresponding matching lines on each side.
Providers can also be called directly without Swing.

### Customizing diff icons

The default icons are drawn in Java. To override one, set a Swing `Icon` in
`UIManager` before creating the panel. To refresh existing controls, call
`SwingUtilities.updateComponentTreeUI(panel)` on the event dispatch thread.

```java
UIManager.put("DiffPanel.previousIcon", previousIcon);
UIManager.put("DiffPanel.regexIcon", regexIcon);
```

| Controls | UIManager keys |
|---|---|
| Previous and next difference | `DiffPanel.previousIcon`, `DiffPanel.nextIcon` |
| Previous and next match | `DiffPanel.findPreviousIcon`, `DiffPanel.findNextIcon` |
| Regular expression, case and whole word | `DiffPanel.regexIcon`, `DiffPanel.matchCaseIcon`, `DiffPanel.wholeWordIcon` |
| Wrap around and highlight all | `DiffPanel.wrapIcon`, `DiffPanel.highlightAllIcon` |
| Close search | `DiffPanel.closeIcon` |

### Customizing diff key bindings

To override a shortcut, set a Swing `KeyStroke` (or a string accepted by
`KeyStroke.getKeyStroke(String)`) in `UIManager` before creating the panel.
To refresh existing controls, call `SwingUtilities.updateComponentTreeUI(panel)`
on the event dispatch thread.

```java
UIManager.put("DiffPanel.findKeyStroke", KeyStroke.getKeyStroke("ctrl K"));
UIManager.put("DiffPanel.nextDifferenceKeyStroke", "F7");
```

| Action | UIManager key | Default |
|---|---|---|
| Open Find bar | `DiffPanel.findKeyStroke` | `Ctrl+F` (`Cmd+F` on macOS) |
| Find next match | `DiffPanel.findNextKeyStroke` | `Enter` |
| Find previous match | `DiffPanel.findPreviousKeyStroke` | `Shift+Enter` |
| Close search | `DiffPanel.closeSearchKeyStroke` | `Escape` |
| Regular expression | `DiffPanel.regexKeyStroke` | Unbound |
| Match case | `DiffPanel.matchCaseKeyStroke` | Unbound |
| Match whole word | `DiffPanel.wholeWordKeyStroke` | Unbound |
| Wrap around | `DiffPanel.wrapKeyStroke` | Unbound |
| Highlight all | `DiffPanel.highlightAllKeyStroke` | Unbound |
| Previous difference | `DiffPanel.previousDifferenceKeyStroke` | Unbound |
| Next difference | `DiffPanel.nextDifferenceKeyStroke` | Unbound |

### Customizing diff colors

By default, `DiffPanel` automatically selects the built-in light or dark
`RSyntaxTextArea` theme from `Panel.background` luminance and tints diff
ranges accordingly. To override individual colors, set `Color` values in
`UIManager` and call `SwingUtilities.updateComponentTreeUI(panel)`:

| Purpose | UIManager keys |
|---|---|
| Added / deleted / changed borders & connectors | `DiffPanel.addedColor`, `DiffPanel.deletedColor`, `DiffPanel.changedColor` |
| Added / deleted / changed line backgrounds | `DiffPanel.addedBackground`, `DiffPanel.deletedBackground`, `DiffPanel.changedBackground` |

# Building

RSyntaxTextArea uses [Gradle](http://gradle.org/) to build.  To compile, run
all unit tests, and create the jar, run:

    ./gradlew build --warning-mode all

RSTA 4.0 and later requires Java 11 to run. If you need to support older
Java versions, use the RSTA version specified in the following table:

| RSTA Version | Required to build (JDK) | Required to run (JRE)  |
|--------------|-------------------------|------------------------|
| 4.x          | 25                      | 11                     |
| 3.x          | 17                      | 8                      |
| 2.6.x        | 6                       | 6                      |

## Regenerating TokenMakers

Most `TokenMaker`s in `org.fife.ui.rsyntaxtextarea.modes` are generated by
[JFlex](https://www.jflex.de/) 1.9.1 from the `.flex` spec next to them.
To regenerate them all, or only some of them, run:

    ./gradlew :RSyntaxTextArea:regenerateTokenMakers
    ./gradlew :RSyntaxTextArea:regenerateTokenMakers -PtokenMakers=JavaTokenMaker,CTokenMaker

Gradle downloads JFlex automatically, and the generated code uses a custom
skeleton (`RSyntaxTextArea/jflex.skeleton`), so the generated files need no
hand-editing.

JFlex always runs on JDK 25, through a Gradle toolchain, because some of the
generated tables depend on the JDK's Unicode data. If you change a `.flex`
spec, commit the regenerated `TokenMaker` with it. CI checks this; to run the
same check locally:

    ./gradlew :RSyntaxTextArea:verifyTokenMakers

# Demos

There are several simple demo applications in the
`RSyntaxTextAreaDemo` submodule.  To run the "main" one, which
shows off syntax highlighting and code folding for several
languages as well as several common configuration options,
run:

```bash
./gradlew RSyntaxTextAreaDemo:run
```

# Example Usage

RSyntaxTextArea is simply a subclass of JTextComponent, so it can be dropped into any Swing application with ease.

```java
import javax.swing.*;
import java.awt.BorderLayout;

import org.fife.ui.rtextarea.*;
import org.fife.ui.rsyntaxtextarea.*;

public class TextEditorDemo extends JFrame {

    public TextEditorDemo() {

        JPanel cp = new JPanel(new BorderLayout());

        RSyntaxTextArea textArea = new RSyntaxTextArea(20, 60);
        textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA);
        textArea.setCodeFoldingEnabled(true);
        RTextScrollPane sp = new RTextScrollPane(textArea);
        cp.add(sp);

        setContentPane(cp);
        setTitle("Text Editor Demo");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        pack();
        setLocationRelativeTo(null);

    }

    public static void main(String[] args) {
        // Start all Swing applications on the EDT.
        SwingUtilities.invokeLater(() -> new TextEditorDemo().setVisible(true));
    }

}
```
# Sister Projects

RSyntaxTextArea provides syntax highlighting, code folding, and many other features out-of-the-box, but when building a code editor you often want to go further.  Below is a list of small add-on libraries that add more complex functionality:

* [AutoComplete](https://github.com/bobbylight/AutoComplete) - Adds code completion to RSyntaxTextArea (or any other JTextComponent).
* [RSTALanguageSupport](https://github.com/bobbylight/RSTALanguageSupport) - Code completion for RSTA for the following languages: Java, JavaScript, HTML, PHP, JSP, Perl, C, Unix Shell.  Built on both RSTA and AutoComplete.
* [SpellChecker](https://github.com/bobbylight/SpellChecker) - Adds squiggle-underline spell checking to RSyntaxTextArea.
* [RSTAUI](https://github.com/bobbylight/RSTAUI) - Common dialogs needed by text editing applications: Find, Replace, Go to Line, File Properties.

# Getting Help

* Add an issue on GitHub
* Peruse [the wiki](https://github.com/bobbylight/RSyntaxTextArea/wiki)
* Check the project's [home page](http://bobbylight.github.io/RSyntaxTextArea/)
