package com.embedlab.app.ui.content;

import com.embedlab.content.ComparisonTable;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;

import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.embedlab.app.ui.content.MarkdownHtml.escape;
import static com.embedlab.app.ui.content.MarkdownHtml.render;

/**
 * Renders a topic page following the template: objectives → explanation → diagrams → worked example →
 * Try it in Workspace → key points → examples → quick-check MCQs → viva questions → formulas.
 * Buttons call back into Java through the {@code app} bridge object.
 */
public final class TopicHtml {
    private TopicHtml() {}

    /** A ready-made example practical linked from a topic. */
    public record ExampleLink(String id, String title, String summary) {}

    public static String topic(CourseModule module, Topic t) { return topic(module, t, id -> Optional.empty(), java.util.List.of()); }

    /**
     * @param tables resolves {@code <!-- table:id -->} markers in the body to comparison tables
     * @param examples example practicals for this topic ("Open this example" buttons)
     */
    public static String topic(CourseModule module, Topic t, Function<String, Optional<ComparisonTable>> tables,
                               java.util.List<ExampleLink> examples) {
        StringBuilder b = new StringBuilder();
        b.append("<div class='summary'>Module ").append(module.number).append(" · ").append(escape(module.title)).append("</div>");
        b.append("<h1>").append(escape(t.title)).append("</h1>");
        if (!t.summary.isBlank()) b.append("<div class='summary'>").append(escape(t.summary)).append("</div>");

        if (!t.objectives.isEmpty()) {
            b.append("<div class='box objectives'><h3>Learning objectives</h3><ul>");
            for (String o : t.objectives) b.append("<li>").append(escape(o)).append("</li>");
            b.append("</ul></div>");
        }

        b.append(withTables(render(t.body), tables));

        for (Topic.Diagram d : t.diagrams) {
            b.append("<div class='diagram'>");
            if (!d.title.isBlank()) b.append("<h3>").append(escape(d.title)).append("</h3>");
            b.append(d.svg);
            if (!d.caption.isBlank()) b.append("<div class='caption'>").append(escape(d.caption)).append("</div>");
            b.append("</div>");
        }

        if (t.workedExample != null) {
            b.append("<div class='box'><h3>Worked example</h3><p>").append(escape(t.workedExample.problem)).append("</p>");
            b.append("<details><summary>Show solution</summary>").append(render(t.workedExample.solution)).append("</details></div>");
        }

        if (t.tryIt != null) {
            b.append("<div class='box'><h3>Try it in Workspace</h3><p>Opens a <b>new blank practical</b> with ");
            b.append(escape(describeTryIt(t.tryIt))).append(" placed as a starting point — change anything you like.</p>");
            if (!t.tryIt.hint.isBlank()) b.append("<p class='summary'>").append(escape(t.tryIt.hint)).append("</p>");
            b.append("<button class='btn' onclick='app.tryIt()'>Try it in Workspace</button> <span class='sim'>SIMULATED</span></div>");
        }

        if (!examples.isEmpty()) {
            b.append("<div class='box'><h3>Example practicals</h3><p>Complete circuits with working programs. Each opens as "
                    + "your own unsaved copy — run it, measure it, change it.</p>");
            for (ExampleLink x : examples) {
                b.append("<p><b>").append(escape(x.title())).append("</b><br><span class='summary'>").append(escape(x.summary()))
                        .append("</span><br><button class='btn secondary' onclick=\"app.openPractical('").append(escape(x.id()))
                        .append("')\">Open this example</button> <span class='sim'>SIMULATED</span></p>");
            }
            b.append("</div>");
        }

        if (!t.keyPoints.isEmpty()) {
            b.append("<div class='box keypoints'><h3>Key points</h3><ul>");
            for (String k : t.keyPoints) b.append("<li>").append(escape(k)).append("</li>");
            b.append("</ul></div>");
        }

        if (!t.examples.isEmpty()) {
            b.append("<h2>Examples</h2>");
            for (int i = 0; i < t.examples.size(); i++) {
                Topic.CodeExample ex = t.examples.get(i);
                b.append("<h3>").append(escape(ex.title)).append(" <span class='tag'>")
                        .append("hal".equals(ex.style) ? "HAL style" : "register".equals(ex.style) ? "register level" : escape(ex.style))
                        .append("</span></h3>");
                if (!ex.explain.isBlank()) b.append(render(ex.explain));
                b.append("<pre><code>").append(escape(ex.code)).append("</code></pre>");
                b.append("<button class='btn secondary' onclick='app.openExample(").append(i).append(")'>Open in Code editor</button>");
            }
        }

        if (!t.quiz.isEmpty()) {
            b.append("<h2>Quick check</h2><div id='quiz'>");
            for (int i = 0; i < t.quiz.size(); i++) {
                Topic.Mcq q = t.quiz.get(i);
                b.append("<div class='q' id='q").append(i).append("' data-answer='").append(q.answer).append("'><b>")
                        .append(i + 1).append(". ").append(escape(q.q)).append("</b>");
                for (int j = 0; j < q.options.size(); j++) {
                    b.append("<label><input type='radio' name='q").append(i).append("' value='").append(j).append("'> ")
                            .append(escape(q.options.get(j))).append("</label>");
                }
                b.append("<div class='exp'>").append(q.explain.isBlank() ? "Correct answer: " + escape(q.options.get(q.answer))
                        : escape(q.explain)).append("</div></div>");
            }
            b.append("<button class='btn' onclick='checkQuiz()'>Check answers</button><div class='result' id='result'></div></div>");
            b.append("<script>function checkQuiz(){var n=").append(t.quiz.size()).append(",ok=0;")
                    .append("for(var i=0;i<n;i++){var d=document.getElementById('q'+i);var a=d.getAttribute('data-answer');")
                    .append("var s=document.querySelector('input[name=q'+i+']:checked');d.className='q '+(s&&s.value==a?'ok':'bad');if(s&&s.value==a)ok++;}")
                    .append("document.getElementById('result').innerText='Score: '+ok+' / '+n;")
                    .append("if(window.app){app.quiz(ok,n);}}</script>");
        }

        if (!t.viva.isEmpty()) {
            b.append("<h2>Viva questions</h2>");
            for (Topic.Viva v : t.viva) {
                b.append("<details><summary>").append(escape(v.q)).append("</summary><p>").append(escape(v.a)).append("</p></details>");
            }
        }

        if (!t.formulas.isEmpty()) {
            b.append("<h2>Formulas</h2><table><tr><th>Name</th><th>Formula</th><th>Note</th></tr>");
            for (Topic.FormulaEntry f : t.formulas) {
                b.append("<tr><td>").append(escape(f.name)).append("</td><td><code>").append(escape(f.expr))
                        .append("</code></td><td>").append(escape(f.note)).append("</td></tr>");
            }
            b.append("</table>");
        }

        b.append("<p style='margin-top:30px'><button class='btn secondary' onclick='app.markDone()'>Mark topic as completed</button></p>");
        return MarkdownHtml.page(b.toString());
    }

    private static final Pattern TABLE_MARK = Pattern.compile("<!--\\s*table:([a-z0-9-]+)\\s*-->");

    static String withTables(String html, Function<String, Optional<ComparisonTable>> tables) {
        Matcher m = TABLE_MARK.matcher(html);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String id = m.group(1);
            String rep = tables.apply(id).map(TopicHtml::table).orElse("<p class='summary'>(table " + escape(id) + " not found)</p>");
            m.appendReplacement(out, Matcher.quoteReplacement(rep));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static int tableSeq;

    /** A comparison table; clicking a heading sorts by that column (numbers numerically). */
    public static String table(ComparisonTable t) {
        String tid = "cmp" + (++tableSeq);
        StringBuilder b = new StringBuilder("<div class='cmp'><table class='sortable' id='").append(tid).append("'><caption>")
                .append(escape(t.title)).append("</caption><thead><tr>");
        for (int c = 0; c < t.columns.size(); c++)
            b.append("<th onclick=\"sortTable('").append(tid).append("',").append(c).append(")\" title='Click to sort'>")
                    .append(escape(t.columns.get(c))).append(" <span class='arrow'>⇅</span></th>");
        b.append("</tr></thead><tbody>");
        for (var row : t.rows) {
            b.append("<tr>");
            for (String cell : row) b.append("<td>").append(escape(cell)).append("</td>");
            b.append("</tr>");
        }
        b.append("</tbody></table>");
        if (!t.caption.isBlank()) b.append("<div class='caption'>").append(escape(t.caption)).append("</div>");
        b.append("</div>").append(SORT_JS);
        return b.toString();
    }

    private static final String SORT_JS = "<script>if(!window.sortTable){window.sortTable=function(id,c){var t=document.getElementById(id);"
            + "var tb=t.tBodies[0];var rows=Array.prototype.slice.call(tb.rows);var asc=t.getAttribute('data-col')!=String(c)||t.getAttribute('data-dir')!='asc';"
            + "function key(r){var s=r.cells[c]?r.cells[c].innerText:'';var n=parseFloat(s.replace(',','.'));return isNaN(n)?s.toLowerCase():n;}"
            + "rows.sort(function(a,b){var x=key(a),y=key(b);if(typeof x!==typeof y){x=String(x);y=String(y);}return (x<y?-1:x>y?1:0)*(asc?1:-1);});"
            + "rows.forEach(function(r){tb.appendChild(r);});t.setAttribute('data-col',c);t.setAttribute('data-dir',asc?'asc':'desc');};}</script>";

    private static String describeTryIt(Topic.TryIt t) {
        int parts = t.components.size();
        StringBuilder s = new StringBuilder();
        if (!t.boards.isEmpty()) s.append(String.join(" + ", t.boards)).append(" board");
        if (parts > 0) {
            if (s.length() > 0) s.append(" and ");
            s.append(parts).append(parts == 1 ? " component" : " components");
        }
        return s.length() == 0 ? "nothing" : s.toString();
    }

    public static String module(CourseModule m, java.util.function.Function<String, String> statusOf) {
        StringBuilder b = new StringBuilder();
        b.append("<div class='summary'>Module ").append(m.number).append("</div><h1>").append(escape(m.title)).append("</h1>");
        b.append("<p class='summary'>").append(escape(m.summary)).append("</p><h2>Topics</h2><ol>");
        for (Topic t : m.topics) {
            b.append("<li><a href='#' onclick=\"app.openTopic('").append(escape(t.id)).append("');return false;\">")
                    .append(escape(t.title)).append("</a> <span class='tag'>").append(statusOf.apply(t.id)).append("</span><br><span class='summary'>")
                    .append(escape(t.summary)).append("</span></li>");
        }
        b.append("</ol>");
        if (!m.flashcards.isEmpty()) {
            b.append("<h2>Revision flashcards</h2>");
            for (CourseModule.Flashcard f : m.flashcards)
                b.append("<details><summary>").append(escape(f.front)).append("</summary><p>").append(escape(f.back)).append("</p></details>");
        }
        return MarkdownHtml.page(b.toString());
    }
}
