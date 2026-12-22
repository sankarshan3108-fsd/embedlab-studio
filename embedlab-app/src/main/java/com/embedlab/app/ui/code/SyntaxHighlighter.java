package com.embedlab.app.ui.code;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Regex-based syntax highlighting for Arduino C/C++, LPC2148 C, ARM GNU assembly, VHDL and Python. */
public final class SyntaxHighlighter {
    private SyntaxHighlighter() {}

    private static final String C_KEYWORDS = "auto|break|case|const|continue|default|do|else|enum|extern|for|goto|if|"
            + "register|return|sizeof|static|struct|switch|typedef|union|volatile|while|true|false|NULL|nullptr|inline|"
            + "__attribute__|__asm__|asm|IRAM_ATTR|HIGH|LOW|INPUT|OUTPUT|INPUT_PULLUP|INPUT_PULLDOWN|RISING|FALLING|CHANGE";
    private static final String C_TYPES = "void|char|short|int|long|float|double|signed|unsigned|bool|_Bool|"
            + "u?int(8|16|32|64)_t|size_t|byte|boolean|hw_timer_t|Preferences|WiFiClient|PubSubClient";
    private static final String LPC_REGS = "PINSEL[0-2]|IO[0-1]?(PIN|SET|DIR|CLR)[0-1]?|EXTINT|EXTMODE|EXTPOLAR|"
            + "VIC[A-Za-z]+[0-9]*|PLL0?[A-Z]+|VPBDIV|U0[A-Z]+|T[01][A-Z]+";

    private static final Pattern C = Pattern.compile(
            "(?<COMMENT>//[^\\n]*|/\\*(.|\\R)*?\\*/)"
                    + "|(?<PREPROC>(?m)^[ \\t]*#[^\\n]*)"
                    + "|(?<STRING>\"([^\"\\\\\\n]|\\\\.)*\"|'([^'\\\\\\n]|\\\\.)*')"
                    + "|(?<REGISTER>\\b(" + LPC_REGS + ")\\b)"
                    + "|(?<KEYWORD>\\b(" + C_KEYWORDS + ")\\b)"
                    + "|(?<TYPE>\\b(" + C_TYPES + ")\\b)"
                    + "|(?<NUMBER>\\b(0[xX][0-9a-fA-F]+|0[bB][01]+|[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?)[uUlLfF]*\\b)");

    private static final Pattern ARM = Pattern.compile(
            "(?<COMMENT>(@|//)[^\\n]*|/\\*(.|\\R)*?\\*/)"
                    + "|(?<STRING>\"([^\"\\\\\\n]|\\\\.)*\")"
                    + "|(?<LABEL>(?m)^[ \\t]*[A-Za-z_.$][A-Za-z0-9_.$]*:)"
                    + "|(?<DIRECTIVE>\\.[A-Za-z_]+\\b)"
                    + "|(?<REGISTER>\\b([Rr]([0-9]|1[0-5])|SP|LR|PC|sp|lr|pc|CPSR(_[cfsx]+)?|SPSR(_[cfsx]+)?|cpsr|spsr)\\b)"
                    + "|(?<NUMBER>#?-?\\b(0[xX][0-9a-fA-F]+|[0-9]+)\\b)");

    private static final Pattern VHDL = Pattern.compile(
            "(?<COMMENT>--[^\\n]*)"
                    + "|(?<STRING>\"[^\"\\n]*\"|'[^'\\n]')"
                    + "|(?<KEYWORD>(?i)\\b(library|use|all|entity|is|port|in|out|inout|buffer|end|architecture|of|begin|signal|"
                    + "variable|constant|type|process|if|then|elsif|else|case|when|others|with|select|downto|to|and|or|not|xor|"
                    + "nand|nor|rising_edge|falling_edge|component|map|generic|for|loop|while|wait|until|after|report|severity)\\b)"
                    + "|(?<TYPE>(?i)\\b(std_logic|std_logic_vector|unsigned|signed|integer|natural|boolean|bit|bit_vector)\\b)"
                    + "|(?<NUMBER>\\b[0-9]+\\b)");

    private static final Pattern PY = Pattern.compile(
            "(?<COMMENT>#[^\\n]*)"
                    + "|(?<STRING>\"\"\"(.|\\R)*?\"\"\"|f?\"([^\"\\\\\\n]|\\\\.)*\"|f?'([^'\\\\\\n]|\\\\.)*')"
                    + "|(?<KEYWORD>\\b(import|as|from|def|return|for|in|range|if|else|elif|while|class|yield|lambda|True|False|None|and|or|not)\\b)"
                    + "|(?<NUMBER>\\b[0-9]+(\\.[0-9]+)?\\b)");

    public static StyleSpans<Collection<String>> compute(String text, String language) {
        Pattern p;
        List<String> groups;
        switch (language == null ? "c" : language) {
            case "arm-asm", "asm" -> { p = ARM; groups = List.of("COMMENT", "STRING", "LABEL", "DIRECTIVE", "REGISTER", "NUMBER"); }
            case "vhdl" -> { p = VHDL; groups = List.of("COMMENT", "STRING", "KEYWORD", "TYPE", "NUMBER"); }
            case "python" -> { p = PY; groups = List.of("COMMENT", "STRING", "KEYWORD", "NUMBER"); }
            default -> { p = C; groups = List.of("COMMENT", "PREPROC", "STRING", "REGISTER", "KEYWORD", "TYPE", "NUMBER"); }
        }
        Matcher m = p.matcher(text);
        int last = 0;
        StyleSpansBuilder<Collection<String>> b = new StyleSpansBuilder<>();
        while (m.find()) {
            String style = null;
            for (String g : groups) {
                if (m.group(g) != null) { style = g.toLowerCase(); break; }
            }
            if (style == null) continue;
            b.add(Collections.singleton("text"), m.start() - last);
            b.add(List.of("text", style), m.end() - m.start());
            last = m.end();
        }
        b.add(Collections.singleton("text"), text.length() - last);
        return b.create();
    }
}
