package tz.com.microfinace.reporting.services;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.reporting.entities.RegulatoryReturn;
import tz.com.microfinace.tenant.dto.TenantResponse;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RegulatoryFormatsTest {
    private final Map<String, Object> data = new LinkedHashMap<>(Map.of(
            "S1", Map.of("title", "Portfolio", "metrics", Map.of("portfolioOutstanding", 1250000.50, "parRatio", 0.0425, "note", "Ok & checked"),
                    "table", Map.of("columns", List.of("Branch", "Loans"), "rows", List.of(List.of("Arusha", 120), List.of("Moshi", 80))))));

    private RegulatoryReturn ret() {
        RegulatoryReturn x = new RegulatoryReturn();
        x.setTemplateCode("BOT-MFI-1");
        x.setPeriod("2026-10");
        x.setReportingDate(LocalDate.of(2026, 10, 31));
        x.setVersion(1);
        return x;
    }

    private TenantResponse tenant() {
        TenantResponse t = mock(TenantResponse.class);
        when(t.getLegalName()).thenReturn("Mwanga MFI");
        when(t.getLicenceNo()).thenReturn("MFI/2024/17");
        return t;
    }

    @Test
    void xbrlIsWellFormedWithMonetaryAndPureFacts() throws Exception {
        String x = RegulatoryFormats.xbrl(ret(), tenant(), data, "http://bot.go.tz/xbrl/mfi", "mfi", "TZS");
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.newDocumentBuilder().parse(new ByteArrayInputStream(x.getBytes(StandardCharsets.UTF_8)));
        assertThat(x).contains("<mfi:S1PortfolioOutstanding contextRef=\"c\" unitRef=\"ccy\" decimals=\"2\">1250000.5</mfi:S1PortfolioOutstanding>")
                .contains("unitRef=\"pure\"").contains("<xbrli:instant>2026-10-31</xbrli:instant>").contains("MFI/2024/17").contains("Ok &amp; checked");
    }

    @Test
    void excelHasTheFiguresAndOneSheetPerTable() throws Exception {
        byte[] xlsx = RegulatoryFormats.excel(ret(), tenant(), data);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(2);
            assertThat(wb.getSheet("S1").getRow(1).getCell(0).getStringCellValue()).isEqualTo("Arusha");
            assertThat(wb.getSheet("S1").getRow(1).getCell(1).getNumericCellValue()).isEqualTo(120);
        }
    }
}
