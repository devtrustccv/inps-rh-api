package cv.inps.rh.processamento.domain.service;

import cv.inps.rh.processamento.application.dto.SoatPdfDTO;
import cv.inps.rh.processamento.application.dto.SoatPdfRowDTO;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatDetalheEntity;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SoatServiceTest {

  private static SoatDetalheEntity linha(String estado, Long diasMan, String remunMan) {
    var d = new SoatDetalheEntity();
    d.setEstado(estado);
    d.setNuTrabAuto(30L);
    d.setVlRemunAuto(new BigDecimal("50000"));
    d.setNuTrabMan(diasMan);
    d.setVlRemunMan(remunMan == null ? null : new BigDecimal(remunMan));
    return d;
  }

  @Test
  void semValorManualValeODoProcessamento() {
    assertEquals(new SoatService.Valores(30L, new BigDecimal("50000")),
        SoatService.valoresVigentes(linha("A", null, null), null));
  }

  @Test
  void valorManualValidadoPrevalece() {
    assertEquals(new SoatService.Valores(20L, new BigDecimal("40000")),
        SoatService.valoresVigentes(linha("A", 20L, "40000"), null));
  }

  @Test
  void alteracaoPorValidarNaoConta() {
    // só a remuneração mudou (45000 já validado -> 10000 proposto)
    assertEquals(new SoatService.Valores(20L, new BigDecimal("45000")),
        SoatService.valoresVigentes(linha("P", 20L, "10000"), Map.of(SoatDetalheCampos.REMUNERACAO, "45000")));
  }

  @Test
  void horasSemanaProporcionaisAosDias() {
    assertEquals(new BigDecimal("29.33"), SoatService.horasSemana(20L));
    assertEquals(new BigDecimal("44.00"), SoatService.horasSemana(30L));
  }

  @Test
  void estrangeiroEntraNaApoliceDeSantiago() {
    assertTrue(SoatService.pertenceAApolice(null, Set.of(12387L, 12388L)));
    assertFalse(SoatService.pertenceAApolice(null, Set.of(12384L)));
    assertTrue(SoatService.pertenceAApolice(12384L, Set.of(12384L)));
  }

  @Test
  void aceitaUuidDaBaseDeDadosSemHifens() {
    assertEquals("59de53a9-7022-6688-e060-1aac0200687e",
        SoatService.toUuid("59DE53A970226688E0601AAC0200687E").toString());
  }

  @Test
  void excelTemUmaLinhaPorColaborador() throws Exception {
    var pessoa = new SoatPdfRowDTO("Ana", "BI", "123", "", 123456789L, "01/01/1990", "F", null, "Técnica", "NÃO",
        new BigDecimal("44.00"), "M", new BigDecimal("50000"), new BigDecimal("600000"), "Não", null);
    var dados = new SoatPdfDTO("15/12/2026", "202612", "AP-1", "01/01/2026", "INPS", "1", null, null, null, "",
        "", "", null, null, null, "", 1, new BigDecimal("600000"), List.of(pessoa));

    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(SoatExcelGenerator.gerar(dados)))) {
      var sheet = wb.getSheet("SOAT");
      var ultima = sheet.getRow(sheet.getLastRowNum());
      assertEquals("Ana", ultima.getCell(0).getStringCellValue());
      assertEquals(600000d, ultima.getCell(13).getNumericCellValue());
      assertEquals(SoatExcelGenerator.COLUNAS[0],
          sheet.getRow(sheet.getLastRowNum() - 1).getCell(0).getStringCellValue());
    }
  }
}
