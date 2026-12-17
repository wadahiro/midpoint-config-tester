package com.evolveum.midpoint.sample.widgets;

import java.util.ArrayList;
import java.util.List;

import org.apache.wicket.extensions.markup.html.repeater.data.grid.ICellPopulator;
import org.apache.wicket.extensions.markup.html.repeater.data.table.AbstractColumn;
import org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable;
import org.apache.wicket.extensions.markup.html.repeater.data.table.IColumn;
import org.apache.wicket.extensions.markup.html.repeater.data.table.PropertyColumn;
import org.apache.wicket.markup.repeater.data.ListDataProvider;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.panel.Panel;
import org.apache.wicket.markup.repeater.Item;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.Model;

import com.evolveum.midpoint.gui.impl.page.admin.ObjectDetailsModels;
import com.evolveum.midpoint.web.application.PanelType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AssignmentType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ContainerPanelConfigurationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;

/**
 * A widget of the sample deployment's own with a table of its own columns, as an add-on's widget has them: a property
 * column (which exports its value), and columns that draw their cell in populateItem (a text computed per row, a
 * progress bar and a date), which have no export value. The rows are the user's assignments.
 */
@PanelType(name = "sampleTable")
public class SampleTablePanel extends Panel {

    /** A row of the table. */
    public static class Line implements java.io.Serializable {
        public final String identifier;
        public final int progress;

        Line(String identifier, int progress) {
            this.identifier = identifier;
            this.progress = progress;
        }

        public String getIdentifier() {
            return identifier;
        }
    }

    public SampleTablePanel(String id, ObjectDetailsModels<UserType> models, ContainerPanelConfigurationType config) {
        super(id);
        List<Line> lines = new ArrayList<>();
        int n = 0;
        for (AssignmentType assignment : models.getObjectType().getAssignment()) {
            lines.add(new Line("item-" + (++n), n * 25));
        }
        List<IColumn<Line, String>> columns = new ArrayList<>();
        columns.add(new PropertyColumn<>(Model.of("Identifier"), "identifier"));
        columns.add(new AbstractColumn<Line, String>(Model.of("Summary")) {
            @Override
            public void populateItem(Item<ICellPopulator<Line>> cell, String componentId, IModel<Line> rowModel) {
                cell.add(new Label(componentId, "Line " + rowModel.getObject().identifier));
            }
        });
        columns.add(new AbstractColumn<Line, String>(Model.of("Progress")) {
            @Override
            public void populateItem(Item<ICellPopulator<Line>> cell, String componentId, IModel<Line> rowModel) {
                cell.add(new Label(componentId, rowModel.getObject().progress + "%"));
            }
        });
        columns.add(new AbstractColumn<Line, String>(Model.of("Due")) {
            @Override
            public void populateItem(Item<ICellPopulator<Line>> cell, String componentId, IModel<Line> rowModel) {
                cell.add(new Label(componentId, "2030-01-0" + (1 + rowModel.getObject().progress / 25)));
            }
        });
        add(new DataTable<>("table", columns, new ListDataProvider<>(lines), 10));
    }
}
