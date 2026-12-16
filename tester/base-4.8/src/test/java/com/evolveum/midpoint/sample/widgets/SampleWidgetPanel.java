package com.evolveum.midpoint.sample.widgets;

import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.panel.Panel;

import com.evolveum.midpoint.gui.impl.page.admin.ObjectDetailsModels;
import com.evolveum.midpoint.web.application.PanelType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ContainerPanelConfigurationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;

/**
 * A widget of the sample deployment's own, as an add-on makes one: a Wicket panel registered by {@code @PanelType}
 * (found because its package is under com.evolveum.midpoint, as midPoint scans) and used as a home page widget's
 * {@code panelType}. It shows a greeting and the number of the user's assignments, so what it shows differs by user.
 */
@PanelType(name = "sampleWidget")
public class SampleWidgetPanel extends Panel {

    public SampleWidgetPanel(String id, ObjectDetailsModels<UserType> models, ContainerPanelConfigurationType config) {
        super(id);
        UserType user = models.getObjectType();
        add(new Label("greeting", "Hello, " + user.getName().getOrig()));
        add(new Label("assignments", "Assignments: " + user.getAssignment().size()));
    }
}
