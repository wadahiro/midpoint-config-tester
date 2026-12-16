package com.github.wadahiro.midpoint.configtester;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;

/**
 * The home page ("/self/dashboard") the GUI renders for a user ({@link Actor#homePage}): its widgets, as the user's
 * compiled GUI profile configures them ({@code homePage/widget}) and the page shows them, each with the texts it
 * shows, a statistic widget's figure, and the rows of a widget that lists. A widget the configuration hides, or the
 * user may not see, is not in {@link #widgets()}. Read once, when {@link Actor#homePage} is called.
 *
 * <pre>{@code
 * HomePage home = t.actor("jack").homePage();
 * assertThat(home.widgetIds()).contains("myAssignments");
 * assertThat(home.widget("myAssignments").rows()).hasSize(2);
 * assertThat(home.widget("pendingRequests").value()).isEqualTo("3");
 * }</pre>
 */
public final class HomePage {

    private final String user;
    private final List<Widget> all = new ArrayList<>();

    HomePage(String user, List<GuiForms.HomeWidget> widgets) {
        this.user = user;
        for (GuiForms.HomeWidget widget : widgets) {
            all.add(new Widget(widget));
        }
    }

    /** The widgets the page shows, in its order: the statistics, then the others. */
    public List<Widget> widgets() {
        return all.stream().filter(Widget::shown).collect(Collectors.toList());
    }

    /** The identifiers of the widgets the page shows. */
    public List<String> widgetIds() {
        return widgets().stream().map(Widget::id).collect(Collectors.toList());
    }

    /** The identifiers of the configured widgets the page does not show (hidden by the configuration). */
    public List<String> hiddenWidgetIds() {
        return all.stream().filter(w -> !w.shown()).map(Widget::id).collect(Collectors.toList());
    }

    /** The widget with the identifier; fails with the shown ones listed when the page shows none. */
    public Widget widget(String id) {
        for (Widget widget : all) {
            if (id.equals(widget.id()) && widget.shown()) {
                return widget;
            }
        }
        throw new AssertionError("The home page of " + (user == null ? "the administrator" : user) + " shows no widget '"
                + id + "'; it shows " + widgetIds() + (hiddenWidgetIds().isEmpty() ? "" : ", hides " + hiddenWidgetIds()));
    }

    @Override
    public String toString() {
        return "home page of " + (user == null ? "the administrator" : user) + ": " + widgetIds();
    }

    /** A widget of the page. */
    public static final class Widget {
        private final GuiForms.HomeWidget widget;

        Widget(GuiForms.HomeWidget widget) {
            this.widget = widget;
        }

        public String id() {
            return widget.identifier;
        }

        /** The widget's panel type ("linkWidget" for a statistic, "myAssignments"...). */
        public String panelType() {
            return widget.panelType;
        }

        /** The label the configuration gives the widget (null: none). */
        public String label() {
            return widget.label;
        }

        public boolean shown() {
            return widget.visible;
        }

        /** The texts the widget shows, in the page's order (labels, figures, the cells of a table). */
        public List<String> texts() {
            return widget.texts;
        }

        /** The texts joined by a space. */
        public String text() {
            return String.join(" ", widget.texts);
        }

        /** A statistic widget's figure, as shown (the count of its view); null when the widget has none. */
        public String value() {
            return widget.value;
        }

        /** The headers of the table's columns that have a value; empty when the widget has no table. */
        public List<String> columns() {
            return widget.table == null ? List.of() : widget.table.columns.stream().filter(c -> c.exportable)
                    .map(c -> c.header).collect(Collectors.toList());
        }

        /** The rows the widget's table shows (a preview's own size), each by column header. */
        public List<Map<String, String>> rows() {
            List<Map<String, String>> out = new ArrayList<>();
            if (widget.table == null) {
                return out;
            }
            for (GuiForms.ViewRow row : widget.table.rows) {
                Map<String, String> cells = new LinkedHashMap<>();
                for (int i = 0; i < widget.table.columns.size(); i++) {
                    GuiForms.ViewColumn column = widget.table.columns.get(i);
                    if (column.exportable) {
                        String value = row.cells.get(i);
                        cells.put(column.header, value == null ? "" : value);
                    }
                }
                out.add(cells);
            }
            return out;
        }

        @Override
        public String toString() {
            return id() + (shown() ? "" : " (hidden)") + texts();
        }
    }
}
