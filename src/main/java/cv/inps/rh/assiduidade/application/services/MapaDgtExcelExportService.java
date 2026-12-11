package cv.inps.rh.assiduidade.application.services;

import cv.inps.rh.shared.infrastructure.persistence.entity.RhVMapaDgtEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.RhVMapaDgtEntityRepository;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Exportar Mapa DGT (Lista Férias, spec 3.1), no formato do modelo oficial "MAPA FÉRIAS_GERAL &lt;ano&gt;_DGT":
 * uma folha "Total" (nº de colaboradores por ilha) e uma folha por ilha, cada uma com o topo do formulário
 * DGT, o cabeçalho em três níveis (grupos, títulos e números 1–25), uma linha por colaborador e o rodapé.
 *
 * <p>A vista {@code RH_V_MAPA_DGT} tem uma linha por período de férias (chave NUM_BENEFICIARIO_PS +
 * DATA_INICIO): aqui juntam-se por colaborador e os períodos (DATA_INICIO–DATA_FIM) vão todos para a
 * coluna 25, como no modelo ("dd/mm/aaaa-dd/mm/aaaa; ..."). As colunas de códigos 10–14 não têm fonte e
 * saem em branco ("Não preencher").
 */
@Service
@RequiredArgsConstructor
public class MapaDgtExcelExportService {

    private final RhVMapaDgtEntityRepository repository;

    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String MES = "MARÇO";
    private static final int LINHA_GRUPOS = 5;   // linha 6 do Excel
    private static final int LINHA_TITULOS = 6;  // linha 7
    private static final int LINHA_NUMEROS = 7;  // linha 8
    private static final int LINHA_NAO_PREENCHER = 8;
    private static final int PRIMEIRA_LINHA_DADOS = 9; // linha 10
    private static final int ULTIMA_COLUNA = 27;  // AB

    private enum Tipo { TEXTO, NUMERO, DATA }

    /** Coluna do modelo: índice (A=0), título (linha 7), número (linha 8, null = sem número) e valor. */
    private record Coluna(int indice, String titulo, Integer numero, Tipo tipo, Function<Colaborador, Object> valor) {
    }

    /** Um colaborador da folha, com os períodos de férias juntos. */
    record Colaborador(RhVMapaDgtEntity dados, int ordem, String ferias) {
    }

    private static final List<Coluna> COLUNAS = List.of(
        new Coluna(0, "", 1, Tipo.NUMERO, c -> c.ordem()),
        new Coluna(2, "Nome", 2, Tipo.TEXTO, c -> c.dados().getNome()),
        new Coluna(3, "Categoria Profisional", 3, Tipo.TEXTO, c -> c.dados().getCategoriaProfissional()),
        new Coluna(4, "Profissão", 4, Tipo.TEXTO, c -> c.dados().getProfissao()),
        new Coluna(5, "Situação na profissão", 5, Tipo.TEXTO, c -> c.dados().getSituacaoProfissao()),
        new Coluna(6, "Habilitação", 6, Tipo.TEXTO, c -> c.dados().getHabilitacao()),
        new Coluna(7, "Nº de Beneficiário da Previdência Social", 7, Tipo.TEXTO, c -> c.dados().getNumBeneficiarioPs()),
        new Coluna(8, null, 8, Tipo.NUMERO, c -> c.dados().getLinha() != null ? c.dados().getLinha() : c.ordem()),
        new Coluna(9, null, 9, Tipo.TEXTO, c -> c.dados().getSexo()),
        new Coluna(10, "Categoria Profissional", 10, Tipo.TEXTO, c -> null),
        new Coluna(11, "Profissão", 11, Tipo.TEXTO, c -> null),
        new Coluna(12, null, 12, Tipo.TEXTO, c -> null),
        new Coluna(13, null, 13, Tipo.TEXTO, c -> null),
        new Coluna(14, null, 14, Tipo.TEXTO, c -> null),
        new Coluna(15, "Nascimento", 15, Tipo.DATA, c -> c.dados().getDataNascimento()),
        new Coluna(16, "Admissão na Empresa", 16, Tipo.DATA, c -> c.dados().getDataAdmissaoEmpresa()),
        new Coluna(17, "Última promoção", 17, Tipo.DATA, c -> c.dados().getDataUltimaPromocao()),
        new Coluna(18, "Base", 18, Tipo.NUMERO, c -> c.dados().getBase()),
        new Coluna(19, "Prestações regulares", 19, Tipo.NUMERO, c -> c.dados().getPrestacoesRegulares()),
        new Coluna(20, "Prestações Irregulares 13º ou outros", 20, Tipo.NUMERO, c -> c.dados().getPrestacoesIrregulares()),
        new Coluna(21, "Horas Extraordinarias", 21, Tipo.NUMERO, c -> c.dados().getHorasExtraordinarias()),
        new Coluna(22, "", null, Tipo.TEXTO, c -> null),
        new Coluna(23, "Mensais", 22, Tipo.NUMERO, c -> c.dados().getMensais()),
        new Coluna(24, "Extraordinárias", null, Tipo.TEXTO, c -> null),
        new Coluna(25, "extraordinarias", 23, Tipo.NUMERO, c -> c.dados().getExtraordinarias()),
        new Coluna(26, null, 24, Tipo.NUMERO, c -> c.dados().getPerNormalTrabSemana()),
        new Coluna(27, null, 25, Tipo.TEXTO, c -> c.ferias())
    );

    /** Larguras do modelo (unidades do Excel = 1/256 de carácter). */
    private static final int[] LARGURAS = {1137, 2417, 10723, 8931, 8988, 4124, 5774, 6200, 2275, 881, 1934, 1536,
        711, 796, 654, 3328, 3328, 3612, 3043, 2787, 3470, 1536, 1280, 1564, 1052, 1024, 1166, 10325};

    @Transactional(readOnly = true)
    public byte[] exportar(List<Long> ilhaIds) {
        List<RhVMapaDgtEntity> dados = ilhaIds == null || ilhaIds.isEmpty()
            ? repository.findAllByOrderByLinhaAscNomeAsc()
            : repository.findByIlhaIdInOrderByLinhaAscNomeAsc(ilhaIds);
        // Linha da vista com a chave (NUM_BENEFICIARIO_PS + DATA_INICIO) a null: o Hibernate devolve null.
        return gerarExcel(dados.stream().filter(Objects::nonNull).toList(), LocalDate.now().getYear());
    }

    static byte[] gerarExcel(List<RhVMapaDgtEntity> dados, int ano) {
        // Ilha → colaboradores (por nome), cada um com os seus períodos de férias.
        Map<String, List<Colaborador>> porIlha = new TreeMap<>();
        dados.stream()
            .collect(Collectors.groupingBy(MapaDgtExcelExportService::ilha, LinkedHashMap::new,
                Collectors.groupingBy(l -> Objects.toString(l.getNumBeneficiarioPs(), "") + "|" + Objects.toString(l.getNome(), ""),
                    LinkedHashMap::new, Collectors.toList())))
            .forEach((ilha, porColab) -> {
                var linhas = porColab.values().stream()
                    .sorted(Comparator.comparing((List<RhVMapaDgtEntity> p) -> Objects.toString(p.getFirst().getNome(), ""),
                        String.CASE_INSENSITIVE_ORDER))
                    .toList();
                var colabs = new ArrayList<Colaborador>(linhas.size());
                for (int i = 0; i < linhas.size(); i++) {
                    colabs.add(new Colaborador(linhas.get(i).getFirst(), i + 1, ferias(linhas.get(i))));
                }
                porIlha.put(ilha, colabs);
            });

        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var estilos = new Estilos(wb);
            folhaTotal(wb, porIlha, estilos);
            var nomesUsados = new HashSet<String>();
            for (var e : porIlha.entrySet()) {
                folhaIlha(wb, nomeFolha(e.getKey(), nomesUsados), e.getKey(), e.getValue(), ano, estilos);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Erro ao gerar o Excel do Mapa DGT", e);
        }
    }

    private static String ilha(RhVMapaDgtEntity l) {
        return l.getIlha() == null || l.getIlha().isBlank() ? "Sem ilha" : l.getIlha().trim();
    }

    /** Períodos de férias do colaborador, como no modelo: "01/07/2026-15/07/2026; 21/12/2026-05/01/2027". */
    static String ferias(List<RhVMapaDgtEntity> periodos) {
        return periodos.stream()
            .filter(p -> p.getDataInicio() != null)
            .sorted(Comparator.comparing(RhVMapaDgtEntity::getDataInicio))
            .map(p -> DMY.format(p.getDataInicio()) + "-" + (p.getDataFim() != null ? DMY.format(p.getDataFim()) : ""))
            .distinct()
            .collect(Collectors.joining("; "));
    }

    private static void folhaTotal(Workbook wb, Map<String, List<Colaborador>> porIlha, Estilos est) {
        Sheet s = wb.createSheet("Total");
        s.setColumnWidth(1, 20 * 256);
        s.setColumnWidth(2, 12 * 256);
        int r = 2;
        int total = 0;
        for (var e : porIlha.entrySet()) {
            Row row = s.createRow(r++);
            texto(row, 1, e.getKey(), est.borda);
            numero(row, 2, e.getValue().size(), est.borda);
            total += e.getValue().size();
        }
        Row row = s.createRow(r);
        texto(row, 1, "Total", est.negritoBorda);
        numero(row, 2, total, est.negritoBorda);
    }

    private static void folhaIlha(Workbook wb, String nomeFolha, String ilha, List<Colaborador> colabs, int ano, Estilos est) {
        Sheet s = wb.createSheet(nomeFolha);
        for (int c = 0; c < LARGURAS.length; c++) s.setColumnWidth(c, LARGURAS[c]);
        s.setColumnHidden(1, true);

        // Topo do formulário DGT.
        texto(linha(s, 1), 21, "Não prencher", null);
        Row r3 = linha(s, 2);
        texto(r3, 2, "PESSOAL DE " + ilha.toUpperCase(Locale.ROOT), est.negrito);
        texto(r3, 20, "1. /_/_/_/_/   /_/", null);
        texto(r3, 25, "11. /_/_/_/", null);
        texto(linha(s, 3), 20, "16. /_/_/_/  /_/", null);
        texto(linha(s, 4), 7, "QUADRO DE PESSOAL/" + MES, est.negrito);

        // Cabeçalho: grupos (linha 6), títulos (7), números (8) e "Não preencher" (9).
        Row grupos = linha(s, LINHA_GRUPOS);
        Row titulos = linha(s, LINHA_TITULOS);
        Row numeros = linha(s, LINHA_NUMEROS);
        titulos.setHeightInPoints(48);
        for (int c = 0; c <= ULTIMA_COLUNA; c++) {
            texto(grupos, c, "", est.cabecalho);
            texto(titulos, c, "", est.cabecalho);
        }
        grupo(s, grupos, 8, 8, true, "Linha", est);
        grupo(s, grupos, 9, 9, true, "Sexo (M ou F)", est);
        grupo(s, grupos, 12, 12, true, "Situação na profissão", est);
        grupo(s, grupos, 13, 13, true, "Habilitação", est);
        grupo(s, grupos, 14, 14, true, "Controle", est);
        grupo(s, grupos, 15, 17, false, "Datas / Ano / mês", est);
        grupo(s, grupos, 18, 22, false, "Remunerações pagas no mês " + capitalizar(MES), est);
        grupo(s, grupos, 23, 25, false, "Horas mensais remuneradas", est);
        grupo(s, grupos, 26, 26, true, "Per. Normal trab.semana", est);
        grupo(s, grupos, 27, 27, true, "Data de inicio e fim de férias no corrente ano", est);
        s.addMergedRegion(new CellRangeAddress(LINHA_GRUPOS, LINHA_TITULOS, 0, 0));
        for (var col : COLUNAS) {
            if (col.titulo() != null && !col.titulo().isEmpty()) texto(titulos, col.indice(), col.titulo(), est.cabecalho);
            if (col.numero() != null) numero(numeros, col.indice(), col.numero(), est.numeroColuna);
        }
        Row naoPreencher = linha(s, LINHA_NAO_PREENCHER);
        texto(naoPreencher, 10, "Não preencher", est.centro);
        s.addMergedRegion(new CellRangeAddress(LINHA_NAO_PREENCHER, LINHA_NAO_PREENCHER, 10, 14));
        s.setAutoFilter(new CellRangeAddress(LINHA_NUMEROS, LINHA_NUMEROS, 0, ULTIMA_COLUNA));
        s.createFreezePane(3, PRIMEIRA_LINHA_DADOS);

        // Uma linha por colaborador.
        int r = PRIMEIRA_LINHA_DADOS;
        for (var colab : colabs) {
            Row row = s.createRow(r++);
            for (var col : COLUNAS) {
                Object v = col.valor().apply(colab);
                if (v == null || (v instanceof String str && str.isEmpty())) continue;
                Cell cell = row.createCell(col.indice());
                switch (col.tipo()) {
                    case DATA -> {
                        cell.setCellValue((LocalDate) v);
                        cell.setCellStyle(est.data);
                    }
                    case NUMERO -> cell.setCellValue(v instanceof BigDecimal b ? b.doubleValue() : ((Number) v).doubleValue());
                    default -> cell.setCellValue(v.toString());
                }
            }
        }

        // Rodapé (a assinatura fica em branco).
        r += 1;
        texto(linha(s, r++), 2, "Instituto Nacional de Previdência Social na Praia, 31 de Março de " + ano, null);
        texto(linha(s, r), 2, "A Comissão Executiva ", null);
        r += 3;
        texto(linha(s, r++), 2, "____________________________________", null);
        texto(linha(s, r), 2, "Presidente", null);
    }

    private static void grupo(Sheet s, Row grupos, int de, int ate, boolean desceAteTitulos, String texto, Estilos est) {
        texto(grupos, de, texto, est.cabecalho);
        int ultimaLinha = desceAteTitulos ? LINHA_TITULOS : LINHA_GRUPOS;
        if (de != ate || desceAteTitulos) s.addMergedRegion(new CellRangeAddress(LINHA_GRUPOS, ultimaLinha, de, ate));
    }

    private static String nomeFolha(String ilha, Set<String> usados) {
        String base = WorkbookUtil.createSafeSheetName(ilha.toUpperCase(Locale.ROOT));
        if (base.equalsIgnoreCase("Total")) base = "TOTAL ILHA";
        String nome = base;
        for (int i = 2; !usados.add(nome.toLowerCase(Locale.ROOT)); i++) nome = base + " (" + i + ")";
        return nome;
    }

    private static String capitalizar(String s) {
        return s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    private static Row linha(Sheet s, int r) {
        Row row = s.getRow(r);
        return row != null ? row : s.createRow(r);
    }

    private static void texto(Row row, int col, String valor, CellStyle estilo) {
        Cell cell = row.getCell(col) != null ? row.getCell(col) : row.createCell(col);
        cell.setCellValue(valor);
        if (estilo != null) cell.setCellStyle(estilo);
    }

    private static void numero(Row row, int col, double valor, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(valor);
        if (estilo != null) cell.setCellStyle(estilo);
    }

    private static final class Estilos {
        final CellStyle cabecalho, numeroColuna, data, negrito, negritoBorda, borda, centro;

        Estilos(Workbook wb) {
            Font bold = wb.createFont();
            bold.setBold(true);
            Font italico = wb.createFont();
            italico.setBold(true);
            italico.setItalic(true);

            cabecalho = wb.createCellStyle();
            cabecalho.setFont(italico);
            cabecalho.setWrapText(true);
            cabecalho.setAlignment(HorizontalAlignment.CENTER);
            cabecalho.setVerticalAlignment(VerticalAlignment.CENTER);
            bordas(cabecalho);

            numeroColuna = wb.createCellStyle();
            numeroColuna.setFont(bold);
            numeroColuna.setAlignment(HorizontalAlignment.CENTER);
            bordas(numeroColuna);

            data = wb.createCellStyle();
            data.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));

            negrito = wb.createCellStyle();
            negrito.setFont(bold);

            borda = wb.createCellStyle();
            bordas(borda);

            negritoBorda = wb.createCellStyle();
            negritoBorda.setFont(bold);
            bordas(negritoBorda);

            centro = wb.createCellStyle();
            centro.setAlignment(HorizontalAlignment.CENTER);
        }

        private static void bordas(CellStyle s) {
            s.setBorderBottom(BorderStyle.THIN);
            s.setBorderTop(BorderStyle.THIN);
            s.setBorderLeft(BorderStyle.THIN);
            s.setBorderRight(BorderStyle.THIN);
        }
    }
}
