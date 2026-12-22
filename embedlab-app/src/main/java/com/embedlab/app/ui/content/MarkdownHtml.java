package com.embedlab.app.ui.content;

import com.embedlab.app.ui.Theme;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

import java.util.List;

/** Markdown → HTML for course pages, with a theme-aware stylesheet. Works fully offline. */
public final class MarkdownHtml {
    private MarkdownHtml() {}

    private static final List<org.commonmark.Extension> EXT = List.of(TablesExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXT).build();
    private static final HtmlRenderer RENDERER = HtmlRenderer.builder().extensions(EXT).build();

    public static String render(String markdown) {
        if (markdown == null || markdown.isBlank()) return "";
        return RENDERER.render(PARSER.parse(markdown))
                .replace("<pre><code class=\"language-formula\">", "<pre class=\"formula\"><code>");
    }

    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Wrap body HTML in a full page using the current theme's colours and the bundled fonts. */
    public static String page(String bodyHtml) {
        boolean dark = Theme.isDark();
        String fg = dark ? "#E6EDF3" : "#1F2328";
        String bg = dark ? "#0D1117" : "#FFFFFF";
        String muted = dark ? "#8B949E" : "#656D76";
        String border = dark ? "#30363D" : "#D0D7DE";
        String codeBg = dark ? "#161B22" : "#F6F8FA";
        String accent = dark ? "#58A6FF" : "#0969DA";
        String good = dark ? "#3FB950" : "#1A7F37";
        String bad = dark ? "#F85149" : "#CF222E";
        String font = MarkdownHtml.class.getResource("/com/embedlab/fonts/IBMPlexSans-Regular.ttf").toExternalForm();
        String fontB = MarkdownHtml.class.getResource("/com/embedlab/fonts/IBMPlexSans-SemiBold.ttf").toExternalForm();
        String mono = MarkdownHtml.class.getResource("/com/embedlab/fonts/IBMPlexMono-Regular.ttf").toExternalForm();
        return "<!DOCTYPE html><html><head><meta charset='utf-8'><style>"
                + "@font-face{font-family:'ELSans';src:url('" + font + "');}"
                + "@font-face{font-family:'ELSans';font-weight:bold;src:url('" + fontB + "');}"
                + "@font-face{font-family:'ELMono';src:url('" + mono + "');}"
                + "body{font-family:'ELSans',sans-serif;font-size:15px;line-height:1.55;color:" + fg + ";background:" + bg
                + ";margin:0;padding:18px 28px 60px 28px;max-width:980px;}"
                + "h1{font-size:1.9em;margin:.2em 0 .1em 0}h2{font-size:1.35em;margin-top:1.4em;border-bottom:1px solid " + border + ";padding-bottom:4px}"
                + "h3{font-size:1.12em;margin-top:1.2em}a{color:" + accent + "}"
                + "code,pre{font-family:'ELMono',monospace;font-size:.9em}"
                + "code{background:" + codeBg + ";padding:1px 4px;border-radius:4px}"
                + "pre{background:" + codeBg + ";border:1px solid " + border + ";border-radius:8px;padding:10px 12px;overflow-x:auto}"
                + "pre code{background:none;padding:0}"
                + "pre.formula,pre:has(code.language-formula){border-left:4px solid " + accent + ";font-size:1.0em}"
                + "table{border-collapse:collapse;margin:10px 0}th,td{border:1px solid " + border + ";padding:5px 10px;text-align:left}"
                + "th{background:" + codeBg + "}"
                + "caption{font-weight:bold;text-align:left;padding:4px 0}.cmp{overflow-x:auto;margin:12px 0}"
                + "table.sortable th{cursor:pointer;white-space:nowrap}table.sortable th:hover{color:" + accent + "}.arrow{color:" + muted + ";font-size:.8em}"
                + ".summary{color:" + muted + ";font-size:1.1em;margin-bottom:10px}"
                + ".box{border:1px solid " + border + ";border-radius:10px;padding:10px 16px;margin:14px 0}"
                + ".box h3{margin-top:4px}"
                + ".objectives{border-left:4px solid " + accent + "}"
                + ".keypoints{border-left:4px solid " + good + "}"
                + ".btn{display:inline-block;background:" + accent + ";color:#fff;border:none;border-radius:6px;padding:7px 14px;"
                + "font-family:'ELSans';font-size:14px;cursor:pointer;margin:4px 6px 4px 0;text-decoration:none}"
                + ".btn.secondary{background:transparent;color:" + accent + ";border:1px solid " + accent + "}"
                + ".diagram{text-align:center;color:" + fg + ";margin:12px 0}.diagram svg{max-width:100%;height:auto}"
                + ".caption{color:" + muted + ";font-size:.92em;margin-top:4px}"
                + ".q{margin:12px 0;padding:8px 12px;border:1px solid " + border + ";border-radius:8px}"
                + ".q label{display:block;padding:3px 0;cursor:pointer}.q .exp{display:none;margin-top:6px;color:" + muted + "}"
                + ".q.ok{border-color:" + good + "}.q.bad{border-color:" + bad + "}.q.ok .exp,.q.bad .exp{display:block}"
                + ".result{font-weight:bold;margin:8px 0}"
                + "details{border:1px solid " + border + ";border-radius:8px;padding:6px 12px;margin:8px 0}"
                + "summary{cursor:pointer;font-weight:bold}"
                + ".sim{display:inline-block;border:1px solid #FB923C;color:" + (dark ? "#FDBA74" : "#9A3412")
                + ";border-radius:10px;padding:1px 8px;font-size:.85em;font-weight:bold}"
                + ".tag{display:inline-block;background:" + codeBg + ";border:1px solid " + border + ";border-radius:10px;padding:0 8px;margin:2px;font-size:.85em}"
                + "</style></head><body>" + bodyHtml + "</body></html>";
    }
}
