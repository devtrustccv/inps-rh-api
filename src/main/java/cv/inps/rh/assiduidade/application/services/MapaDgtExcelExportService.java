package cv.inps.rh.assiduidade.application.services;

import cv.inps.rh.shared.infrastructure.persistence.entity.RhVMapaDgtEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.RhVMapaDgtEntityRepository;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/**
 * Exportar Mapa DGT (Lista Férias, spec 3.1): Excel com uma linha por colaborador da vista
 * {@code RH_V_MAPA_DGT}, filtrado pelas ilhas escolhidas no modal. Duas linhas de cabeçalho como no
 * modelo da DGT: os títulos e, por baixo, o número de cada coluna. As colunas de códigos
 * (Categoria/Profissão/Situação/Habilitação/Controle) não têm fonte na vista e saem em branco.
 */
@Service
@RequiredArgsConstructor
public class MapaDgtExcelExportService {

    private final RhVMapaDgtEntityRepository repository;

    private enum Tipo { TEXTO, NUMERO, DATA }

    private record Coluna(String titulo, Tipo tipo, Function<RhVMapaDgtEntity, Object> valor) {
    }

    private static final Function<RhVMapaDgtEntity, Object> VAZIO = l -> null;

    private static final List<Coluna> COLUNAS = List.of(
        new Coluna("Nome", Tipo.TEXTO, RhVMapaDgtEntity::getNome),
        new Coluna("Categoria Profisional", Tipo.TEXTO, RhVMapaDgtEntity::getCategoriaProfissional),
        new Coluna("Profissão", Tipo.TEXTO, RhVMapaDgtEntity::getProfissao),
        new Coluna("Situação na profissão", Tipo.TEXTO, RhVMapaDgtEntity::getSituacaoProfissao),
        new Coluna("Habilitação", Tipo.TEXTO, RhVMapaDgtEntity::getHabilitacao),
        new Coluna("Nº de Beneficiário da Previdência Social", Tipo.TEXTO, RhVMapaDgtEntity::getNumBeneficiarioPs),
        new Coluna("Linha", Tipo.NUMERO, RhVMapaDgtEntity::getLinha),
        new Coluna("Sexo (M ou F)", Tipo.TEXTO, RhVMapaDgtEntity::getSexo),
        new Coluna("Categoria Profissional", Tipo.TEXTO, VAZIO),
        new Coluna("Profissão", Tipo.TEXTO, VAZIO),
        new Coluna("Situação na profissão", Tipo.TEXTO, VAZIO),
        new Coluna("Habilitação", Tipo.TEXTO, VAZIO),
        new Coluna("Controle", Tipo.TEXTO, VAZIO),
        new Coluna("Nascimento", Tipo.DATA, RhVMapaDgtEntity::getDataNascimento),
        new Coluna("Admissão na Empresa", Tipo.DATA, RhVMapaDgtEntity::getDataAdmissaoEmpresa),
        new Coluna("Última promoção", Tipo.DATA, RhVMapaDgtEntity::getDataUltimaPromocao),
        new Coluna("Base", Tipo.NUMERO, RhVMapaDgtEntity::getBase),
        new Coluna("Prestações regulares", Tipo.NUMERO, RhVMapaDgtEntity::getPrestacoesRegulares),
        new Coluna("Prestações Irregulares", Tipo.NUMERO, RhVMapaDgtEntity::getPrestacoesIrregulares),
        new Coluna("Horas Extraordinárias", Tipo.NUMERO, RhVMapaDgtEntity::getHorasExtraordinarias),
        new Coluna("Mensais", Tipo.NUMERO, RhVMapaDgtEntity::getMensais),
        new Coluna("Extraordinárias", Tipo.NUMERO, RhVMapaDgtEntity::getExtraordinarias),
        new Coluna("Extraordinárias", Tipo.NUMERO, RhVMapaDgtEntity::getExtraordinarias),
        new Coluna("Per. Normal trab. semana", Tipo.NUMERO, RhVMapaDgtEntity::getPerNormalTrabSemana),
        new Coluna("Data de início", Tipo.DATA, RhVMapaDgtEntity::getDataInicio),
        new Coluna("Data de fim", Tipo.DATA, RhVMapaDgtEntity::getDataFim),
        new Coluna("Férias no corrente ano (início)", Tipo.NUMERO, RhVMapaDgtEntity::getFeriasDataInicio),
        new Coluna("Férias no corrente ano (fim)", Tipo.NUMERO, RhVMapaDgtEntity::getFeriasDataFim)
    );

    @Transactional(readOnly = true)
    public byte[] exportar(List<Long> ilhaIds) {
        List<RhVMapaDgtEntity> dados = ilhaIds == null || ilhaIds.isEmpty()
            ? repository.findAllByOrderByLinhaAscNomeAsc()
            : repository.findByIlhaIdInOrderByLinhaAscNomeAsc(ilhaIds);
        // Linha da vista com a chave (NUM_BENEFICIARIO_PS + DATA_INICIO) a null: o Hibernate devolve null
        // e o export rebentava com NPE (500). Fica de fora até a vista ter uma chave sempre preenchida.
        return gerarExcel(dados.stream().filter(java.util.Objects::nonNull).toList());
    }

    static byte[] gerarExcel(List<RhVMapaDgtEntity> dados) {
        try (Workbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = wb.createSheet("Mapa DGT");

            CellStyle tituloStyle = wb.createCellStyle();
            Font negrito = wb.createFont();
            negrito.setBold(true);
            tituloStyle.setFont(negrito);
            tituloStyle.setWrapText(true);
            tituloStyle.setAlignment(HorizontalAlignment.CENTER);
            tituloStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            tituloStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            tituloStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            bordas(tituloStyle);

            CellStyle numeroColStyle = wb.createCellStyle();
            numeroColStyle.setFont(negrito);
            numeroColStyle.setAlignment(HorizontalAlignment.CENTER);
            bordas(numeroColStyle);

            CellStyle dataStyle = wb.createCellStyle();
            dataStyle.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));

            // Coluna 1 = número de ordem; as restantes seguem COLUNAS (2..n).
            Row titulos = sheet.createRow(0);
            titulos.setHeightInPoints(60);
            Row numeros = sheet.createRow(1);
            celula(titulos, 0, "", tituloStyle);
            celula(numeros, 0, "1", numeroColStyle);
            for (int i = 0; i < COLUNAS.size(); i++) {
                celula(titulos, i + 1, COLUNAS.get(i).titulo(), tituloStyle);
                celula(numeros, i + 1, String.valueOf(i + 2), numeroColStyle);
            }
            sheet.setAutoFilter(new CellRangeAddress(1, 1, 0, COLUNAS.size()));
            sheet.createFreezePane(2, 2);

            int rowIdx = 2;
            for (RhVMapaDgtEntity linha : dados) {
                Row row = sheet.createRow(rowIdx);
                row.createCell(0).setCellValue(rowIdx - 1);
                for (int i = 0; i < COLUNAS.size(); i++) {
                    Coluna c = COLUNAS.get(i);
                    Cell cell = row.createCell(i + 1);
                    Object v = c.valor().apply(linha);
                    if (v == null) continue;
                    switch (c.tipo()) {
                        case DATA -> {
                            cell.setCellStyle(dataStyle);
                            cell.setCellValue((LocalDate) v);
                        }
                        case NUMERO -> cell.setCellValue(v instanceof BigDecimal b ? b.doubleValue() : ((Number) v).doubleValue());
                        default -> cell.setCellValue(v.toString());
                    }
                }
                rowIdx++;
            }

            sheet.setColumnWidth(0, 6 * 256);
            sheet.setColumnWidth(1, 40 * 256);
            for (int i = 2; i <= COLUNAS.size(); i++) {
                sheet.setColumnWidth(i, 16 * 256);
            }

            wb.write(out);
            return out.toByteArray();

        } catch (IOException e) {
            throw new RuntimeException("Erro ao gerar o Excel do Mapa DGT", e);
        }
    }

    private static void celula(Row row, int col, String valor, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(valor);
        cell.setCellStyle(estilo);
    }

    private static void bordas(CellStyle s) {
        s.setBorderBottom(BorderStyle.THIN);
        s.setBorderTop(BorderStyle.THIN);
        s.setBorderLeft(BorderStyle.THIN);
        s.setBorderRight(BorderStyle.THIN);
    }
}
