package com.evolveum.midpoint.sample.widgets;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.panel.Panel;
import org.apache.wicket.model.Model;

import com.evolveum.midpoint.gui.impl.page.admin.ObjectDetailsModels;
import com.evolveum.midpoint.web.application.PanelType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AssignmentType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ContainerPanelConfigurationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;
import com.evolveum.wicket.chartjs.ChartData;
import com.evolveum.wicket.chartjs.ChartDataset;
import com.evolveum.wicket.chartjs.ChartJsPanel;
import com.evolveum.wicket.chartjs.DoughnutChartConfiguration;

/**
 * A widget of the sample deployment's own that draws a doughnut chart, as the campaigns widget of 4.10 does: the user's
 * assignments by the type of their target, with a title and the total beside the chart. What it draws differs by user.
 */
@PanelType(name = "sampleChart")
public class SampleChartPanel extends Panel {

    public SampleChartPanel(String id, ObjectDetailsModels<UserType> models, ContainerPanelConfigurationType config) {
        super(id);
        UserType user = models.getObjectType();
        Map<String, Integer> byType = new LinkedHashMap<>();
        for (AssignmentType assignment : user.getAssignment()) {
            String type = assignment.getTargetRef() == null || assignment.getTargetRef().getType() == null
                    ? "Other" : assignment.getTargetRef().getType().getLocalPart();
            byType.merge(type, 1, Integer::sum);
        }
        DoughnutChartConfiguration configuration = new DoughnutChartConfiguration();
        ChartData data = new ChartData();
        ChartDataset dataset = new ChartDataset();
        byType.forEach((type, count) -> {
            data.addLabel(type);
            dataset.addData(count);
        });
        data.addDataset(dataset);
        configuration.setData(data);
        add(new Label("chartTitle", "Assignments by type"));
        add(new Label("chartValue", String.valueOf(user.getAssignment().size())));
        add(new ChartJsPanel<>("chart", Model.of(configuration)));
    }
}
