package com.github.wadahiro.midpoint.configtester;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.function.BiFunction;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;

/**
 * The list the GUI shows a user for an object collection view ({@link Actor#collectionView}), read from the page
 * midPoint's GUI renders for them: the rows their authorizations let the view's collection find, and the value of
 * each column as the GUI exports it (what its CSV export writes): a column of an item, an expression column, the
 * name. The rows are read a page of {@value #PAGE_SIZE} at a time, as the iteration (or any method that needs them)
 * reaches them, so a long list is never rendered whole; the first page and the page read last stay as they were read: after a change,
 * read the view again. {@link #rows()}, {@link #names()} and {@link #exportCsv()} hold the whole list.
 *
 * <pre>{@code
 * CollectionView people = t.actor("helpdesk").collectionView("people");
 * assertThat(people.names()).containsExactly("jack", "ann");
 * assertThat(people.row("jack").column("Full name")).isEqualTo("Jack Sparrow");
 * for (CollectionView.Row row : people) { ... }   // pages on by itself
 * }</pre>
 *
 * {@link #columns()} are the columns the GUI shows with a header, in its order; a cell's value is the text the page
 * draws in it (its visible labels), else what the column exports: a cell that draws nothing (a reference to an object
 * that is deleted) is empty, never the component's class name. A column that is only drawn (a progress bar, a deadline)
 * has no export value, so it is read from what is drawn.
 * A column without a header (an icon, a checkbox, the actions) is not one. The CSV export has only the columns the GUI
 * exports. Two columns with the same header are told apart by position ({@link Row#values()} keeps the last).
 */
public final class CollectionView implements Iterable<CollectionView.Row> {

    /** The rows the GUI's table shows on a page, as read. */
    public static final int PAGE_SIZE = 100;

    private final String user;
    private final GuiForms.ViewTable table;
    private final BiFunction<Integer, Integer, GuiForms.ViewTable> pager;
    private final int pageSize;
    /** The first page (the columns and the count come from it) and the page read last: never the pages walked by. */
    private final List<Row> first;
    private int lastIndex = -1;
    private List<Row> last = List.of();

    /** The first page is read now (the columns, the count); the others when asked for or reached. */
    CollectionView(String user, int pageSize, BiFunction<Integer, Integer, GuiForms.ViewTable> pager) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("The page size is at least 1: " + pageSize);
        }
        this.user = user;
        this.pageSize = pageSize;
        this.pager = pager;
        this.table = pager.apply(0, pageSize);
        this.first = toRows(table);
    }

    private List<Row> toRows(GuiForms.ViewTable page) {
        List<Row> out = new ArrayList<>();
        for (GuiForms.ViewRow row : page.rows) {
            out.add(new Row(row));
        }
        return List.copyOf(out);
    }

    /** The number of pages of {@code pageSize} rows (at least one, an empty list being one empty page). */
    public int pageCount() {
        return Math.max(1, (table.total + pageSize - 1) / pageSize);
    }

    /** The rows per page this view reads. */
    public int pageSize() {
        return pageSize;
    }

    /**
     * The rows of one page (counted from 0), read when asked for, in the GUI's order. Fails when the list has no such page.
     */
    public List<Row> page(int index) {
        if (index < 0 || index >= pageCount()) {
            throw new AssertionError(describe() + " has " + pageCount() + " pages of " + pageSize + " rows: no page " + index);
        }
        if (index == 0) {
            return first;
        }
        if (index != lastIndex) {
            // not kept beyond the next page: a walk through a long list holds a page at a time
            last = toRows(pager.apply(index, pageSize));
            lastIndex = index;
        }
        return last;
    }

    /** The rows from {@code offset} (counted from 0), at most {@code limit} of them: the pages that hold them are read. */
    public List<Row> rows(int offset, int limit) {
        List<Row> out = new ArrayList<>();
        for (int at = Math.max(offset, 0); at < table.total && out.size() < limit; at++) {
            List<Row> page = page(at / pageSize);
            out.add(page.get(at % pageSize));
        }
        return out;
    }

    /** The rows in the GUI's order, a page read when the iteration reaches it. */
    @Override
    public Iterator<Row> iterator() {
        return new Iterator<>() {
            private int next;

            @Override
            public boolean hasNext() {
                return next < table.total;
            }

            @Override
            public Row next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                int at = next++;
                return page(at / pageSize).get(at % pageSize);
            }
        };
    }

    public java.util.stream.Stream<Row> stream() {
        return java.util.stream.StreamSupport.stream(spliterator(), false);
    }

    /** The view's identifier. */
    public String id() {
        return table.view;
    }

    /** The headers of the columns that have a value, in the GUI's order. */
    public List<String> columns() {
        return table.columns.stream().filter(c -> !c.header.isBlank()).map(c -> c.header).collect(Collectors.toList());
    }

    /** The rows, in the GUI's order (the view's sorting, else by name), every page of them. */
    public List<Row> rows() {
        return rows(0, table.total);
    }

    /** The number of rows of the list (every page), as the GUI's table counts them; no page is read for it. */
    public int count() {
        return table.total;
    }

    /** The names of the rows' objects, in the GUI's order. */
    public List<String> names() {
        return rows().stream().map(Row::name).collect(Collectors.toList());
    }

    /** The row of the object (by name or OID); fails with the rows listed when there is none. */
    public Row row(String nameOrOid) {
        for (Row row : this) {
            if (nameOrOid.equals(row.name()) || nameOrOid.equals(row.oid())) {
                return row;
            }
        }
        throw new AssertionError(describe() + " has no row '" + nameOrOid + "'; its rows: " + names());
    }

    /**
     * The list as the GUI's CSV export writes it: the header, then a line per row, of the columns that have a value
     * (not the export dialog's column picker or row limit), as one text. The whole text is in memory: for a long list
     * write it as {@link #exportCsv(Appendable)} or read it as {@link #exportCsvAsStream()}. Fails when the GUI hides the export
     * button from the user.
     */
    public String exportCsv() {
        StringBuilder out = new StringBuilder();
        exportCsv(out);
        return out.toString();
    }

    /**
     * {@link #exportCsv()} written to {@code out} line by line, a page of rows read as the writing reaches it: the list
     * is never whole in memory (a file's writer, say).
     */
    public void exportCsv(Appendable out) {
        try {
            for (String line : (Iterable<String>) exportCsvAsStream()::iterator) {
                out.append(line).append("\r\n");
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * The lines of the CSV export (the header first, without the line break), each read from its page when the stream
     * reaches it: {@code exportCsvAsStream().limit(10)} reads one page. Fails when the GUI hides the export button from the user.
     */
    public java.util.stream.Stream<String> exportCsvAsStream() {
        if (!table.exportable) {
            throw new AssertionError(describe() + " may not export: the GUI shows no CSV export button (the user lacks the "
                    + "authorization http://midpoint.evolveum.com/xml/ns/public/security/authorization-ui-3#adminCSVexport)");
        }
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < table.columns.size(); i++) {
            if (table.columns.get(i).exportable) {
                at.add(i);
            }
        }
        return java.util.stream.Stream.concat(
                java.util.stream.Stream.of(at.stream().map(i -> csv(table.columns.get(i).header))
                        .collect(Collectors.joining(","))),
                stream().map(row -> at.stream().map(i -> csv(row.exported(i))).collect(Collectors.joining(","))));
    }

    private static String csv(String value) {
        String text = value == null ? "" : value;
        return text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")
                ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }

    private String describe() {
        return "the view '" + table.view + "' of " + (user == null ? "the administrator" : user);
    }

    @Override
    public String toString() {
        return describe() + ": columns " + columns() + ", " + table.total + " rows"
                + (table.total <= pageSize ? ": " + rows() : "");
    }

    /** A row: an object the view lists. */
    public final class Row {
        private final GuiForms.ViewRow row;

        Row(GuiForms.ViewRow row) {
            this.row = row;
        }

        /** What the column exports for the cell at the position (the CSV export's value). */
        String exported(int position) {
            String value = row.cells.get(position);
            return value == null ? "" : value;
        }

        public String name() {
            return row.name;
        }

        public String oid() {
            return row.oid;
        }

        /** The value of the column with the header, as the GUI exports it (empty: the GUI shows none). */
        public String column(String header) {
            for (int i = 0; i < table.columns.size(); i++) {
                GuiForms.ViewColumn column = table.columns.get(i);
                if (column.header.equals(header)) {
                    String value = row.drawn.get(i);
                    return value == null ? "" : value;
                }
            }
            throw new AssertionError(describe() + " has no column '" + header + "'; its columns: " + columns());
        }

        /** The values of all columns that have one, by header. */
        public Map<String, String> values() {
            Map<String, String> out = new LinkedHashMap<>();
            for (String header : columns()) {
                out.put(header, column(header));
            }
            return out;
        }

        @Override
        public String toString() {
            return row.name + values();
        }
    }
}
