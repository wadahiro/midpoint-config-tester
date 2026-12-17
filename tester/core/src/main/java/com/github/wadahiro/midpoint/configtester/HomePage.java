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
 * shows, a statistic widget's figure, the rows of a widget that lists, and the data of the charts it draws. A widget the configuration hides, or the
 * user may not see, is not in {@link #widgets()}. Read once, when {@link Actor#homePage} is called.
 *
 * <pre>{@code
 * HomePage home = t.actor("jack").homePage();
 * assertThat(home.widgetIds()).contains("myAssignments");
 * assertThat(home.widget("myAssignments").rows()).hasSize(2);
 * assertThat(home.widget("pendingRequests").value()).isEqualTo("3");
 * assertThat(home.widget("campaigns").chart().segments()).containsEntry("In review", 3);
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

        /**
         * The headers of the table's columns, in the GUI's order (a column without a header, an icon or a button, is not
         * one); empty when the widget has no table.
         */
        public List<String> columns() {
            return widget.table == null ? List.of() : widget.table.columns.stream().filter(c -> !c.header.isBlank())
                    .map(c -> c.header).collect(Collectors.toList());
        }

        /**
         * The rows the widget's table shows (a preview's own size), each by column header: the value the column exports,
         * or for a column of the widget's own (a cell it draws itself) what the GUI draws in the cell.
         */
        public List<Map<String, String>> rows() {
            List<Map<String, String>> out = new ArrayList<>();
            if (widget.table == null) {
                return out;
            }
            for (GuiForms.ViewRow row : widget.table.rows) {
                Map<String, String> cells = new LinkedHashMap<>();
                for (int i = 0; i < widget.table.columns.size(); i++) {
                    GuiForms.ViewColumn column = widget.table.columns.get(i);
                    if (!column.header.isBlank()) {
                        String value = row.drawn.get(i);
                        cells.put(column.header, value == null ? "" : value);
                    }
                }
                out.add(cells);
            }
            return out;
        }

        /**
         * The charts the widget draws (Chart.js panels, as the campaigns widget of 4.10 draws its doughnut), each read from
         * its configuration: the canvas the browser draws has no text. Empty when the widget has none.
         */
        public List<Chart> charts() {
            return widget.charts.stream().map(Chart::new).collect(Collectors.toList());
        }

        /**
         * The links the widget shows: the "View all" at the bottom of a list widget, a link widget's own link, each an
         * action of the widget's configuration as the GUI drew it (an action the user may not use is not drawn). Empty
         * when the widget has none.
         */
        public List<Link> links() {
            return widget.links.stream().map(Link::new).collect(Collectors.toList());
        }

        /**
         * The widget's link of the action's identifier (the name its configuration gives the action: midPoint's own
         * widgets name it "viewAll", a custom widget's is its own); fails listing the links when there is not one.
         */
        public Link link(String identifier) {
            List<Link> found = links().stream().filter(l -> identifier.equals(l.id())).collect(Collectors.toList());
            if (found.size() != 1) {
                throw new AssertionError("The widget '" + id() + "' draws " + found.size() + " links '" + identifier
                        + "'; its links: " + links());
            }
            return found.get(0);
        }

        /** The widget's one link, whatever its identifier or label; fails when it has none, or several (then use {@link #links()}). */
        public Link link() {
            List<Link> all = links();
            if (all.size() != 1) {
                throw new AssertionError("The widget '" + id() + "' draws " + all.size() + " links, not one; its links: "
                        + all);
            }
            return all.get(0);
        }

        /** The widget's one chart; fails when it has none, or several (then use {@link #charts()}). */
        public Chart chart() {
            List<Chart> charts = charts();
            if (charts.size() != 1) {
                throw new AssertionError("The widget '" + id() + "' draws " + charts.size() + " charts"
                        + (charts.isEmpty() ? " (a Chart.js panel is read; another way of drawing has no data to read)"
                                : ": use charts()"));
            }
            return charts.get(0);
        }

        @Override
        public String toString() {
            return id() + (shown() ? "" : " (hidden)") + texts();
        }
    }

    /**
     * A link of a widget (a list widget's "View all", a link widget's link): an action of the widget's configuration with the label the GUI shows for it
     * (in the actor's language) and where it leads. {@link #url()} is the address the GUI sends the user to when they
     * click it, as the GUI builds it: the target URL, with the panel and the collection the action names as the
     * {@code panelId} and {@code collectionId} parameters (midPoint's context path is not in it).
     */
    public static final class Link {
        private final GuiForms.WidgetLink link;

        /** For tests of the tester itself. */
        Link(GuiForms.WidgetLink link) {
            this.link = link;
        }

        /** The action's identifier ("viewAll"). */
        public String id() {
            return link.identifier;
        }

        /** The label the GUI shows (null: it has none). */
        public String label() {
            return link.label;
        }

        /** The target URL of the configuration ("/admin/myWorkItems"; null: the action leads to a page class). */
        public String targetUrl() {
            return link.targetUrl;
        }

        /** The page class the action leads to (null: it leads to a URL). */
        public String pageClass() {
            return link.pageClass;
        }

        /** The panel of the page the action opens (the {@code panelId} parameter); null: none. */
        public String panelId() {
            return link.panelIdentifier;
        }

        /** The collection the action opens ({@code collectionId}); null: none. */
        public String collectionId() {
            return link.collectionIdentifier;
        }

        /** The address the GUI sends the user to: the target URL with its {@code panelId} and {@code collectionId}. */
        public String url() {
            StringBuilder out = new StringBuilder(link.targetUrl == null ? "" : link.targetUrl);
            String separator = out.indexOf("?") < 0 ? "?" : "&";
            if (link.panelIdentifier != null && !link.panelIdentifier.isEmpty()) {
                out.append(separator).append("panelId=").append(link.panelIdentifier);
                separator = "&";
            }
            if (link.collectionIdentifier != null && !link.collectionIdentifier.isEmpty()) {
                out.append(separator).append("collectionId=").append(link.collectionIdentifier);
            }
            return out.toString();
        }

        @Override
        public String toString() {
            return id() + " '" + label() + "' -> " + url();
        }
    }

    /**
     * A chart of a widget: what a Chart.js panel is configured to draw. A doughnut or a pie has one dataset, a value for
     * each label ({@link #segments()}); a chart with several has {@link #datasets()}.
     */
    public static final class Chart {
        private final GuiForms.WidgetChart chart;

        Chart(GuiForms.WidgetChart chart) {
            this.chart = chart;
        }

        /** The chart's type ("doughnut", "pie", "bar", "line"...). */
        public String type() {
            return chart.type;
        }

        /** The title the panel shows beside the chart (null: none). */
        public String title() {
            return chart.title;
        }

        /** The value the panel shows beside the chart, as shown (null: none). */
        public String value() {
            return chart.value;
        }

        /** The labels of the chart's segments or points, in the order drawn. */
        public List<String> labels() {
            return chart.labels;
        }

        /**
         * The values of the first dataset, one for each label, as texts like everything read from the GUI (a number as
         * its plain decimal: 2, 2L and 2.0 are "2"; a value that is no number as its text; none as empty).
         */
        public List<String> values() {
            return datasets().isEmpty() ? List.of() : datasets().get(0).values();
        }

        /**
         * The first dataset by label: the segments of a doughnut or a pie (a label the chart repeats keeps its last
         * value; read {@link #labels()} and {@link #values()} for such a chart).
         */
        public Map<String, String> segments() {
            Map<String, String> out = new LinkedHashMap<>();
            List<String> values = values();
            for (int i = 0; i < chart.labels.size() && i < values.size(); i++) {
                out.put(chart.labels.get(i), values.get(i));
            }
            return out;
        }

        /** The datasets of the chart. */
        public List<Series> datasets() {
            return chart.datasets.stream().map(Series::new).collect(Collectors.toList());
        }

        @Override
        public String toString() {
            return "chart " + chart.type + " " + segments();
        }
    }

    /** A dataset of a chart. */
    public static final class Series {
        private final GuiForms.ChartSeries series;

        Series(GuiForms.ChartSeries series) {
            this.series = series;
        }

        /** The dataset's label (null: none). */
        public String label() {
            return series.label;
        }

        /** The dataset's values as texts (see {@link Chart#values()}), one for each label of the chart. */
        public List<String> values() {
            return series.values;
        }
    }
}
