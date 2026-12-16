package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectCollectionType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.RichHyperlinkType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserInterfaceElementVisibilityType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;
import com.github.wadahiro.midpoint.common.MidPointLine;
import com.github.wadahiro.midpoint.configtester.sample.access.Users;
import com.github.wadahiro.midpoint.tester.GuiProfile;

/**
 * The users' GUI profiles as midPoint compiled them at login ({@link Actor#guiProfile}), over the sample deployment
 * {@code scenarios/access}: the system configuration's {@code adminGuiConfiguration} for everyone, merged with the
 * Department manager role's, which the manager of IT gets from the org's inducement. On 4.4+ the GUI adds its default
 * view of each type (allUsers...), as in production.
 */
@MidPointConfigTest("classpath:scenarios/access/midpoint-config-tester.yaml")
class GuiProfileScenarioTest {

    @Test
    void everyoneHasTheSystemConfigurations(MidPointConfigTester t) {
        GuiProfile jack = t.actor(Users.JACK).guiProfile();

        assertThat(jack.views(UserType.COMPLEX_TYPE)).extracting(GuiProfile.CollectionView::identifier)
                .containsExactlyInAnyOrderElementsOf(withTheGuisDefault(t, "people"));
        assertThat(jack.view(UserType.COMPLEX_TYPE, "people").label()).isEqualTo("People");
        assertThat(jack.additionalMenuLinks()).extracting(RichHyperlinkType::getLabel).containsExactly("Service desk");
        assertThat(jack.defaultTimezone()).isEqualTo("UTC");
        assertThat(jack.featureVisibility("orgTreeExpandAll")).isEqualTo(UserInterfaceElementVisibilityType.VISIBLE);
    }

    /** The role's configuration after the system configuration's: its view added, its time zone, hidden wins. */
    @Test
    void theManagerHasTheInducedRolesToo(MidPointConfigTester t) {
        GuiProfile manager = t.actor(Users.IT_MANAGER).guiProfile();

        assertThat(manager.views(UserType.COMPLEX_TYPE)).extracting(GuiProfile.CollectionView::identifier)
                .containsExactlyInAnyOrderElementsOf(withTheGuisDefault(t, "people", "department-members"));
        assertThat(manager.view(UserType.COMPLEX_TYPE, "department-members").label()).isEqualTo("My department");
        assertThat(manager.defaultTimezone()).isEqualTo("Asia/Tokyo");
        assertThat(manager.featureVisibility("orgTreeExpandAll")).isEqualTo(UserInterfaceElementVisibilityType.HIDDEN);
        assertThat(manager.additionalMenuLinks()).extracting(RichHyperlinkType::getLabel)
                .containsExactly("Service desk");
    }

    /**
     * Whether the side menu lists a view of the deployment, by the line's rule. 4.4+: a view that is not hidden (4.8+:
     * nor the default view).
     * 4.0: also the collection's reference, resolved as the user: the End user role does not read object
     * collections, so no view is in the menu of an end user, while the Department manager role reads them.
     */
    @Test
    void theMenuListsTheViewsByTheLinesRule(MidPointConfigTester t) {
        GuiProfile manager = t.actor(Users.IT_MANAGER).guiProfile();

        assertThat(manager.views(UserType.COMPLEX_TYPE)).filteredOn(v -> !v.identifier().equals("allUsers"))
                .extracting(GuiProfile.CollectionView::inMenu).containsOnly(true);
        assertThat(t.midpoint().actor("it-manager").get(ObjectCollectionType.class, "People").value()).isNotNull();
        // an end user does not get the views' collection: on 4.0 the view is not in the menu
        assertThat(t.midpoint().actor("jack").get(ObjectCollectionType.class, "People").value()).isNull();
        assertThat(t.actor(Users.JACK).guiProfile().view(UserType.COMPLEX_TYPE, "people").inMenu())
                .isEqualTo(!t.line().equals("4.0"));
        // the administrator reads everything
        assertThat(t.actor("administrator").guiProfile().view(UserType.COMPLEX_TYPE, "people").inMenu()).isTrue();
    }

    /** The deployment's views of users, and on 4.4+ the GUI's default one. */
    private static java.util.List<String> withTheGuisDefault(MidPointConfigTester t, String... views) {
        java.util.List<String> all = new java.util.ArrayList<>(java.util.List.of(views));
        if (!t.line().equals("4.0")) {
            all.add("allUsers");
        }
        if (MidPointLine.compare(t.line(), "4.8") >= 0) {
            // the 4.8 overlay's views with columns
            all.addAll(java.util.List.of("people-costs", "people-broken"));
        }
        return all;
    }
}
