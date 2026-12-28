package cv.inps.rh.processamento.domain.service;

import cv.inps.rh.processamento.application.dto.SoatPdfDTO;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;

/** Ficheiro SOAT para a seguradora (spec 3.6.3), com os mesmos dados e colunas do PDF. */
final class SoatExcelGenerator {

  static final String[] COLUNAS = {
      "NOME COMPLETO (*)", "TIPO DOC. IDENT. (*)", "Nº DOC. IDENT. (*)", "DATA VALIDADE", "NIF (*)",
      "DATA NASCIMENTO", "SEXO (*)", "SITUAÇÃO (*)", "PROFISSÃO (*)", "APRENDIZ OU ESTAGIÁRIO (*)",
      "Nº HORAS SEMANA (*)", "HORA / DIA / MÊS (*)", "RETRIBUIÇÃO HORA / DIÁRIO / MENSAL (*)",
      "RETRIBUIÇÃO ANUAL (*)", "TRABALHADOR TEMPORARIAMENTE NO ESTRANGEIRO (*)", "OBSERVAÇÕES"
  };

  private SoatExcelGenerator() {
  }

  static byte[] gerar(SoatPdfDTO dados) {
    try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      var sheet = wb.createSheet("SOAT");

      var negrito = wb.createFont();
      negrito.setBold(true);
      var rotulo = wb.createCellStyle();
      rotulo.setFont(negrito);
      var cabecalho = wb.createCellStyle();
      cabecalho.setFont(negrito);
      cabecalho.setWrapText(true);
      cabecalho.setAlignment(HorizontalAlignment.CENTER);
      cabecalho.setVerticalAlignment(VerticalAlignment.CENTER);
      cabecalho.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
      cabecalho.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      cabecalho.setBorderBottom(BorderStyle.THIN);
      var montante = wb.createCellStyle();
      montante.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));

      int r = titulo(sheet, 0, rotulo, "SEGURO DE ACIDENTES DE TRABALHO - QUADRO DE PESSOAL A SEGURAR E RETRIBUIÇÕES");
      r = titulo(sheet, r + 1, rotulo, "DADOS DO TOMADOR DE SEGURO");

      Object[][] topo = {
          {"NOME", dados.nomeInstituicao()},
          {"NIF", dados.nifInstituicao()},
          {"COD CAE", dados.codCae()},
          {"ATIVIDADE ECONÓMICA", dados.atividadeEconomica()},
          {"Nº CERTIDÃO COMERCIAL (NC)", dados.numeroCertidaoComercial()},
          {"DATA VALIDADE NC", dados.dataValidadeCertidao()},
          {"TELEFONE", dados.telefone()},
          {"TELEMÓVEL", dados.telemovel()},
          {"EMAIL", dados.email()},
          {"MORADA", dados.morada()},
          {"LOCALIDADE", dados.localidade()},
          {"CONCELHO", dados.concelho()},
          {"APÓLICE Nº", dados.numeroApolice()},
          {"DATA INÍCIO DA APÓLICE", dados.dataInicioApolice()},
          {"DATA DE REFERÊNCIA (*)", dados.referencia()},
          {"Nº TOTAL DE PESSOAS SEGURAS", dados.totalPessoas()},
          {"MASSA SALARIAL ANUAL SEGURA", dados.massaSalarialAnual()},
          {"SEGURO NOVO / EXISTENTE", null},
          {"MODALIDADE", null},
      };
      for (var par : topo) {
        var linha = sheet.createRow(r++);
        valor(linha, 0, par[0], rotulo);
        valor(linha, 1, par[1], par[1] instanceof BigDecimal ? montante : null);
      }
      r++;

      var linhaCabecalho = sheet.createRow(r++);
      for (int c = 0; c < COLUNAS.length; c++) {
        valor(linhaCabecalho, c, COLUNAS[c], cabecalho);
        sheet.setColumnWidth(c, (c == 0 ? 38 : c == 8 ? 28 : 18) * 256);
      }

      for (var p : dados.pessoas()) {
        var linha = sheet.createRow(r++);
        Object[] valores = {
            p.nome(), p.tipoDocumento(), p.numeroDocumento(), p.dataValidadeDocumento(), p.nif(),
            p.dataNascimento(), p.sexo(), p.situacao(), p.profissao(), p.aprendizEstagiario(),
            p.horasSemana(), p.retribuicaoHoraDiaMes(), p.retribuicaoHoraDiarioMensal(),
            p.retribuicaoAnual(), p.temporariamenteEstrangeiro(), p.observacoes()
        };
        for (int c = 0; c < valores.length; c++)
          valor(linha, c, valores[c], valores[c] instanceof BigDecimal ? montante : null);
      }

      wb.write(out);
      return out.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("Erro ao gerar o Excel do SOAT", e);
    }
  }

  private static int titulo(Sheet sheet, int r, CellStyle estilo, String texto) {
    valor(sheet.createRow(r), 0, texto, estilo);
    sheet.addMergedRegion(new CellRangeAddress(r, r, 0, 8));
    return r + 1;
  }

  private static void valor(Row linha, int coluna, Object v, CellStyle estilo) {
    var celula = linha.createCell(coluna);
    if (estilo != null)
      celula.setCellStyle(estilo);
    if (v instanceof BigDecimal n)
      celula.setCellValue(n.doubleValue());
    else if (v instanceof Integer n)
      celula.setCellValue(n);
    else if (v != null)
      celula.setCellValue(v.toString());
  }
}
