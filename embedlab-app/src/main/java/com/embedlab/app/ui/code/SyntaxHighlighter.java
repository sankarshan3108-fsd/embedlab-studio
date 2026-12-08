package com.embedlab.app.ui.code;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Regex-based syntax highlighting for C, 8051 assembly and RISC-V assembly. */
public final class SyntaxHighlighter {
    private SyntaxHighlighter() {}

    private static final String C_KEYWORDS = "auto|break|case|const|continue|default|do|else|enum|extern|for|goto|if|"
            + "register|return|sizeof|static|struct|switch|typedef|union|volatile|while|true|false|NULL|ISR|__interrupt|inline";
    private static final String C_TYPES = "void|char|short|int|long|float|double|signed|unsigned|bool|_Bool|"
            + "u?int(8|16|32|64)_t|size_t|byte|boolean";

    private static final Pattern C = Pattern.compile(
            "(?<COMMENT>//[^\\n]*|/\\*(.|\\R)*?\\*/)"
                    + "|(?<PREPROC>(?m)^[ \\t]*#[^\\n]*)"
                    + "|(?<STRING>\"([^\"\\\\\\n]|\\\\.)*\"|'([^'\\\\\\n]|\\\\.)*')"
                    + "|(?<REGISTER>\\b(GPIO[ABC]_[A-Z]+|TIM[0-3]_[A-Z0-9]+|EXTI_[A-Z]+|NVIC_[A-Z0-9]+|SYS_[A-Z]+|ADC_[A-Z0-9]+|UART[01]_[A-Z]+|DAC_[A-Z]+|SPI0_[A-Z]+|I2C0_[A-Z]+|WDT_[A-Z]+|DMA_[A-Z0-9]+|CAN0_[A-Z0-9]+)\\b)"
                    + "|(?<KEYWORD>\\b(" + C_KEYWORDS + ")\\b)"
                    + "|(?<TYPE>\\b(" + C_TYPES + ")\\b)"
                    + "|(?<NUMBER>\\b(0[xX][0-9a-fA-F]+|0[bB][01]+|[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?)[uUlLfF]*\\b)");

    private static final Pattern ASM = Pattern.compile(
            "(?<COMMENT>[;#][^\\n]*)"
                    + "|(?<STRING>\"([^\"\\\\\\n]|\\\\.)*\"|'([^'\\\\\\n]|\\\\.)*')"
                    + "|(?<LABEL>(?m)^[ \\t]*[A-Za-z_.$][A-Za-z0-9_.$]*:)"
                    + "|(?<DIRECTIVE>\\.[A-Za-z]+\\b|\\b(ORG|DB|DW|EQU|END|DS|BIT|SET)\\b)"
                    + "|(?<REGISTER>\\b([xX]([12]?[0-9]|3[01])|zero|ra|sp|gp|tp|t[0-6]|s([0-9]|1[01])|a[0-7]|fp|"
                    + "[Rr][0-7]|A|B|C|DPTR|PC|ACC|PSW|SP|P[0-3]|TMOD|TCON|TH[01]|TL[01]|SCON|SBUF|IE|IP|@R[01]|@DPTR|@A\\+DPTR|@A\\+PC)\\b)"
                    + "|(?<NUMBER>#?\\b([0-9][0-9A-Fa-f]*[HhBb]?|0[xX][0-9a-fA-F]+)\\b)");

    public static StyleSpans<Collection<String>> compute(String text, String language) {
        Pattern p = "c".equals(language) ? C : ASM;
        Matcher m = p.matcher(text);
        int last = 0;
        StyleSpansBuilder<Collection<String>> b = new StyleSpansBuilder<>();
        List<String> groups = "c".equals(language)
                ? List.of("COMMENT", "PREPROC", "STRING", "REGISTER", "KEYWORD", "TYPE", "NUMBER")
                : List.of("COMMENT", "STRING", "LABEL", "DIRECTIVE", "REGISTER", "NUMBER");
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
