package cv.inps.rh.assiduidade.application.services;

import cv.inps.rh.shared.infrastructure.persistence.entity.RhVMapaDgtEntity;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapa DGT no formato do modelo oficial (MAPA FÉRIAS_GERAL 2026_DGT.xls). */
class MapaDgtExcelExportServiceTest {

  private static RhVMapaDgtEntity linha(String ilha, String nome, String benef, LocalDate ini, LocalDate fim) {
    var e = new RhVMapaDgtEntity();
    ReflectionTestUtils.setField(e, "ilha", ilha);
    ReflectionTestUtils.setField(e, "nome", nome);
    ReflectionTestUtils.setField(e, "numBeneficiarioPs", benef);
    ReflectionTestUtils.setField(e, "dataInicio", ini);
    ReflectionTestUtils.setField(e, "dataFim", fim);
    ReflectionTestUtils.setField(e, "categoriaProfissional", "TÉCNICOS SUPERIORES");
    ReflectionTestUtils.setField(e, "situacaoProfissao", "Trab.p/c outrem");
    ReflectionTestUtils.setField(e, "habilitacao", "Licenciatura");
    ReflectionTestUtils.setField(e, "sexo", "F");
    ReflectionTestUtils.setField(e, "dataNascimento", LocalDate.of(1988, 10, 13));
    ReflectionTestUtils.setField(e, "dataAdmissaoEmpresa", LocalDate.of(2012, 3, 5));
    ReflectionTestUtils.setField(e, "base", new BigDecimal("156590"));
    ReflectionTestUtils.setField(e, "prestacoesIrregulares", new BigDecimal("156590"));
    ReflectionTestUtils.setField(e, "mensais", new BigDecimal("140"));
    ReflectionTestUtils.setField(e, "perNormalTrabSemana", new BigDecimal("35"));
    return e;
  }

  private static String txt(Sheet s, int r, int c) {
    Row row = s.getRow(r);
    if (row == null || row.getCell(c) == null) return null;
    Cell cell = row.getCell(c);
    return cell.getCellType() == CellType.NUMERIC ? String.valueOf((long) cell.getNumericCellValue()) : cell.getStringCellValue();
  }

  @Test
  void segueOModeloDaDgt() throws Exception {
    var dados = List.of(
        linha("Santiago", "Zeca Tavares", "17000001", LocalDate.of(2026, 12, 21), LocalDate.of(2027, 1, 6)),
        linha("Santiago", "Abigail Mendes", "17322151", LocalDate.of(2026, 7, 20), LocalDate.of(2026, 8, 18)),
        linha("Santiago", "Zeca Tavares", "17000001", LocalDate.of(2026, 3, 23), LocalDate.of(2026, 4, 7)),
        linha("São Vicente", "Adilen Vasconcelos", "12050115", LocalDate.of(2026, 4, 13), LocalDate.of(2026, 4, 28)));

    byte[] xlsx = MapaDgtExcelExportService.gerarExcel(dados, 2026);
    String destino = System.getProperty("mapaDgt.out");
    if (destino != null) Files.write(Path.of(destino), xlsx);

    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      // Folha Total + uma por ilha.
      assertThat(wb.getNumberOfSheets()).isEqualTo(3);
      assertThat(wb.getSheetName(0)).isEqualTo("Total");
      Sheet total = wb.getSheet("Total");
      assertThat(txt(total, 2, 1)).isEqualTo("Santiago");
      assertThat(txt(total, 2, 2)).isEqualTo("2");
      assertThat(txt(total, 3, 1)).isEqualTo("São Vicente");
      assertThat(txt(total, 4, 1)).isEqualTo("Total");
      assertThat(txt(total, 4, 2)).isEqualTo("3");

      Sheet st = wb.getSheet("SANTIAGO");
      assertThat(txt(st, 2, 2)).isEqualTo("PESSOAL DE SANTIAGO");
      assertThat(txt(st, 4, 7)).isEqualTo("QUADRO DE PESSOAL/MARÇO");
      assertThat(txt(st, 5, 18)).isEqualTo("Remunerações pagas no mês Março");
      assertThat(txt(st, 5, 27)).isEqualTo("Data de inicio e fim de férias no corrente ano");
      assertThat(txt(st, 6, 2)).isEqualTo("Nome");
      // Números das colunas 1–25 nas posições do modelo.
      assertThat(txt(st, 7, 0)).isEqualTo("1");
      assertThat(txt(st, 7, 2)).isEqualTo("2");
      assertThat(txt(st, 7, 21)).isEqualTo("21");
      assertThat(txt(st, 7, 22)).isNull();
      assertThat(txt(st, 7, 23)).isEqualTo("22");
      assertThat(txt(st, 7, 25)).isEqualTo("23");
      assertThat(txt(st, 7, 27)).isEqualTo("25");
      assertThat(st.isColumnHidden(1)).isTrue();

      // Uma linha por colaborador, por nome, com os períodos juntos na coluna 25.
      assertThat(txt(st, 9, 2)).isEqualTo("Abigail Mendes");
      assertThat(txt(st, 9, 0)).isEqualTo("1");
      assertThat(txt(st, 9, 27)).isEqualTo("20/07/2026-18/08/2026");
      assertThat(txt(st, 10, 2)).isEqualTo("Zeca Tavares");
      assertThat(txt(st, 10, 27)).isEqualTo("23/03/2026-07/04/2026; 21/12/2026-06/01/2027");
      assertThat(txt(st, 10, 8)).isEqualTo("2");
      assertThat(txt(st, 11, 2)).isNull();
      assertThat(txt(st, 12, 2)).isEqualTo("Instituto Nacional de Previdência Social na Praia, 31 de Março de 2026");

      Sheet sv = wb.getSheet("SÃO VICENTE");
      assertThat(txt(sv, 2, 2)).isEqualTo("PESSOAL DE SÃO VICENTE");
      assertThat(txt(sv, 9, 2)).isEqualTo("Adilen Vasconcelos");
    }
  }

  @Test
  void semDadosGeraSoOTotal() throws Exception {
    byte[] xlsx = MapaDgtExcelExportService.gerarExcel(List.of(), 2026);
    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      assertThat(wb.getNumberOfSheets()).isEqualTo(1);
      assertThat(txt(wb.getSheet("Total"), 2, 2)).isEqualTo("0");
    }
  }
}
