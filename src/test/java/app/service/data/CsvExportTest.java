package app.service.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CsvExportTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "plain | plain",
            "`a, b` | `\"a, b\"`",
            "`say \"hi\"` | `\"say \"\"hi\"\"\"`",
            "=SUM(A1:A9) | '=SUM(A1:A9)",
            "+1 | '+1",
            "-cmd | '-cmd",
            "@user | '@user",
            "`=HYPERLINK(\"x\",\"y\")` | `\"'=HYPERLINK(\"\"x\"\",\"\"y\"\")\"`"})
    void quotesAndNeutralizesFormulas(String input, String expected) {
        assertThat(CsvExport.cell(input)).isEqualTo(expected);
    }

    @Test
    void timeEntriesUseLocalTimesAndTaskDetails() throws Exception {
        StringWriter out = new StringWriter();

        CsvExport.timeEntries(JsonFormatTest.sample(), ZoneId.of("America/New_York"),
                Instant.parse("2026-03-02T11:30:00.123Z"), out);

        assertThat(out.toString().split("\r\n")).containsExactly(
                "date,start,end,minutes,task,category,note,running",
                "2026-03-02,2026-03-02 04:00,2026-03-02 05:00,60,Gym,Health,set 1,false",
                "2026-03-02,2026-03-02 05:00,,90,Dentist,Old,,true");
    }

    @Test
    void tasksDescribeTheirRule() throws Exception {
        StringWriter out = new StringWriter();

        CsvExport.tasks(JsonFormatTest.sample(), out);

        String[] lines = out.toString().split("\r\n");
        assertThat(lines[0]).isEqualTo("id,title,category,start_date,start_time,planned_minutes,repeat,archived,notes");
        assertThat(lines[1]).isEqualTo(
                "10,Gym,Health,2026-03-02,07:00,90,\"WEEKLY every 2 on MONDAY,THURSDAY until 2026-12-31\",false,"
                        + "\"legs, then \"\"core\"\"\"");
        assertThat(lines[2]).isEqualTo("11,Rent,,2026-03-02,,,MONTHLY every 1 on day 31 for 12 times,false,");
    }
}
