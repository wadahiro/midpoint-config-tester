package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.evolveum.midpoint.xml.ns._public.common.common_3.InternalsConfigurationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.OperationResultHandlingStrategyType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SystemConfigurationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.OperationResultStatusType;

/**
 * Report imports (4.4+) by the import script of {@code scenarios/report-import}: by the administrator, or as a user,
 * as when the user imports in the GUI (the script's {@code actor} is the user).
 */
@MidPointConfigTest("classpath:scenarios/report-import/midpoint-config-tester.yaml")
class ReportImportScenarioTest {

    static final List<String> LINES = List.of("\"name\"", "\"jdoe\"");

    @Test
    void anImportByTheAdministrator(MidPointConfigTester t) {
        assumeFalse("4.0".equals(t.midpoint().line()), "midPoint 4.0 has no report import");

        var in = t.midpoint().reports().importFrom("import-descriptions", LINES);

        assertThat(in.status()).isEqualTo(OperationResultStatusType.SUCCESS);
        t.user("jdoe").hasItem("description", "imported by administrator");
    }

    @Test
    void anImportAsAUser(MidPointConfigTester t) {
        assumeFalse("4.0".equals(t.midpoint().line()), "midPoint 4.0 has no report import");

        var in = t.midpoint().reports().importFrom("import-descriptions", LINES, "ann");

        assertThat(in.status()).isEqualTo(OperationResultStatusType.SUCCESS);
        t.user("jdoe").hasItem("description", "imported by ann");
    }

    @Test
    void eachOfTheFirstTenFailedRowsHasItsError(MidPointConfigTester t) {
        assumeFalse("4.0".equals(t.midpoint().line()), "midPoint 4.0 has no report import");
        List<String> lines = new ArrayList<>(List.of("\"name\"", "\"jdoe\""));
        for (int i = 0; i < 30; i++) {
            lines.add("\"nobody" + i + "\"");
        }

        var in = t.midpoint().reports().importFrom("import-descriptions", lines);

        assertThat(in.status()).isEqualTo(OperationResultStatusType.PARTIAL_ERROR);
        assertThat(in.errors()).hasSize(10).allSatisfy(e -> assertThat(e).contains("Cannot get property 'oid'"));
        assertThat(in.errorsHidden()).isEqualTo(20);
    }

    /** The limit is midPoint's: the system configuration's handling of operation results. */
    @Test
    void theSystemConfigurationSetsHowManyFailedRowsAreKept(MidPointConfigTester t) {
        assumeFalse("4.0".equals(t.midpoint().line()), "midPoint 4.0 has no report import");
        t.midpoint().modify(SystemConfigurationType.class, "SystemConfiguration", SystemConfigurationType.F_INTERNALS,
                new InternalsConfigurationType().operationResultHandlingStrategy(
                        new OperationResultHandlingStrategyType().global(true).subresultStripThreshold(100)));
        List<String> lines = new ArrayList<>(List.of("\"name\""));
        for (int i = 0; i < 30; i++) {
            lines.add("\"nobody" + i + "\"");
        }

        var in = t.midpoint().reports().importFrom("import-descriptions", lines);

        assertThat(in.errors()).hasSize(30);
        assertThat(in.errorsHidden()).isZero();
    }

    @Test
    void aRowFailingAfterManyThatSucceedHasItsError(MidPointConfigTester t) {
        assumeFalse("4.0".equals(t.midpoint().line()), "midPoint 4.0 has no report import");
        List<String> lines = new ArrayList<>(List.of("\"name\""));
        lines.addAll(Collections.nCopies(20, "\"jdoe\""));
        lines.add("\"nobody\"");

        var in = t.midpoint().reports().importFrom("import-descriptions", lines);

        assertThat(in.errors()).singleElement().asString().contains("Cannot get property 'oid'");
    }
}
