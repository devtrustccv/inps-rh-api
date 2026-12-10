package cv.inps.rh.funcionario.infrastructure.services;

import cv.inps.rh.funcionario.application.service.DeclaracaoReportService;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.documento.DocumentoSaidaRenderer;
import cv.inps.rh.shared.infrastructure.persistence.entity.DeclaracaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.RhVRelacaoLaboralEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DeclaracaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.DefinicaoRemuneracaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.DomainEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.RhVRelacaoLaboralEntityRepository;
import cv.inps.rh.shared.util.PdfGenerator;
import cv.inps.rh.shared.util.ValorPorExtenso;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Declarações da DARH (Transversal). Um só template ({@code templates/declaracao/declaracao.html}) com a moldura
 * comum aos modelos — logótipo, título, local e data, signatário, número NN/DARH/ano e rodapé; o texto de cada tipo
 * vem do Documento de Saída do tipo (RH_T_PARAM_DOC_OUTPUT) com os marcadores calculados em {@link #valores}.
 */
@Service
@RequiredArgsConstructor
public class DeclaracaoReportServiceImpl implements DeclaracaoReportService {

  private static final Logger LOGGER = LoggerFactory.getLogger(DeclaracaoReportServiceImpl.class);

  private static final String TEMPLATE = "declaracao/declaracao";
  private static final Locale PT = Locale.of("pt");
  private static final DateTimeFormatter DATA_EXTENSO = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", PT);
  private static final DateTimeFormatter MES_ANO = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", PT);
  private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter DATA_TERMINO = DateTimeFormatter.ofPattern("dd-MM-yyyy");

  /**
   * O marcador ${descontos} fica sozinho numa linha do texto e passa a esta marca (sem caracteres de HTML, para
   * sobreviver ao escape do motor); depois do render é trocada pela tabela de descontos.
   */
  private static final String MARCA_DESCONTOS = "DECLARACAO_TABELA_DESCONTOS";

  private final DeclaracaoEntityRepository declaracaoRepository;
  private final DocumentoSaidaRenderer documentoSaidaRenderer;
  private final RhVRelacaoLaboralEntityRepository relacaoLaboralRepository;
  private final DomainEntityRepository domainEntityRepository;
  private final DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoRepository;
  private final DeclaracaoDados dados;
  private final PdfGenerator pdfGenerator;

  @Transactional(readOnly = true)
  @Override
  public byte[] gerarDeclaracao(String declaracaoId) {
    var declaracao = declaracaoRepository.findByUuid(UUID.fromString(declaracaoId)).orElseThrow(
        () -> IgrpResponseStatusException.notFound("Declaracao not found for id: " + declaracaoId));

    var recibo = funcionario(declaracao) != null ? dados.ultimoRecibo(funcionario(declaracao).getId()).orElse(null) : null;
    var doc = documentoSaidaRenderer.render(declaracao.getTipoDeclaracao(), valores(declaracao, recibo));

    var linhasAssinatura = doc.getAssinadoPor() == null ? new String[0] : doc.getAssinadoPor().strip().split("\\R");
    var ano = declaracao.getAnoNumero() != null ? declaracao.getAnoNumero() : LocalDate.now().getYear();

    Map<String, Object> data = new HashMap<>();
    data.put("titulo", doc.getTitulo());
    data.put("corpo", corpoHtml(doc.getCorpoHtml(), recibo));
    data.put("dataEmissao", DATA_EXTENSO.format(LocalDate.now()));
    data.put("signatario", linhasAssinatura.length > 0 ? linhasAssinatura[0].strip() : null);
    data.put("signatarioCargo", Arrays.stream(linhasAssinatura).skip(1).map(String::strip).toList());
    data.put("numero", (declaracao.getNumero() != null ? String.valueOf(declaracao.getNumero()) : "______") + "/DARH/" + ano);
    data.put("watermark", !"SIM".equalsIgnoreCase(declaracao.getDecisaoRh()));
    return pdfGenerator.generate(TEMPLATE, data);
  }

  private static FuncionarioEntity funcionario(DeclaracaoEntity declaracao) {
    return declaracao.getPedidoId() != null ? declaracao.getPedidoId().getFunId() : declaracao.getFunId();
  }

  /**
   * Marcadores que qualquer declaração pode usar no texto — cada tipo usa os que precisa. Para um marcador novo,
   * acrescentar aqui (ver docs/guia_documentos_saida_marcadores.html).
   */
  private Map<String, Object> valores(DeclaracaoEntity declaracao, DeclaracaoDados.Recibo recibo) {
    var v = new LinkedHashMap<String, Object>();
    var funcionario = funcionario(declaracao);
    if (funcionario != null) {
      v.put("nomeColaborador", funcionario.getNome());
      v.put("nif", funcionario.getNif());
      if (funcionario.getDataNascimento() != null)
        v.put("dataNascimento", DATA.format(funcionario.getDataNascimento()));
      dados.dataAdmissao(funcionario.getId()).ifPresent(d -> v.put("dataAdmissao", MES_ANO.format(d)));
      v.put("processoDisciplinar", dados.temProcessoDisciplinarPendente(funcionario.getId())
          ? "Informa-se ainda que o(a) mesmo(a) tem processo disciplinar pendente com o INPS."
          : "Informa-se ainda que o(a) mesmo(a) não tem processo disciplinar pendente com o INPS.");
    }
    if (declaracao.getTiprelId() != null) {
      relacaoLaboralRepository.findById(declaracao.getTiprelId().getId()).ifPresent(r -> relacao(v, r));
      var vencimento = definicaoRemuneracaoRepository.vencimentosAtivosHoje(declaracao.getTiprelId().getId());
      if (!vencimento.isEmpty()) {
        v.put("vencimento", escudos(vencimento.getFirst()));
        v.put("vencimentoExtenso", ValorPorExtenso.escudos(vencimento.getFirst()));
      }
    }
    if (recibo != null && recibo.iliquido() != null) {
      v.put("salarioIliquido", escudos(recibo.iliquido()));
      v.put("salarioIliquidoExtenso", ValorPorExtenso.escudos(recibo.iliquido()));
    }
    v.put("descontos", MARCA_DESCONTOS);
    v.put("finalidade", declaracao.getFinalidade() == null ? null
        : domainEntityRepository.getActiveDomainByCode("FINALIDADE_DECLARACAO")
            .getOrDefault(declaracao.getFinalidade(), declaracao.getFinalidade()));
    v.put("entidadeDestinatario", declaracao.getEntidadeDestinado());
    v.put("dataPedido", declaracao.getDataPedido() != null ? DATA_EXTENSO.format(declaracao.getDataPedido()) : null);
    v.put("dataEmissao", DATA_EXTENSO.format(LocalDate.now()));
    return v;
  }

  private static void relacao(Map<String, Object> v, RhVRelacaoLaboralEntity r) {
    v.put("cargo", r.getCargoDesc());
    v.put("categoria", r.getEscalaoDesc());
    v.put("carreira", r.getCarreiraDesc());
    v.put("vinculo", r.getVinculoDesc());
    v.put("direcao", r.getDirecaoDesc());
    v.put("seccao", r.getSeccaoDesc());
    v.put("ilha", capitalizar(r.getLocalTrabIlha()));
    v.put("tipoContrato", tipoContrato(r.getContratoDesc()));
  }

  /** "Contrato Indeterminado" → "tempo indeterminado" (a frase dos modelos é "contrato por tempo …"). */
  static String tipoContrato(String contratoDesc) {
    if (contratoDesc == null || contratoDesc.isBlank()) return null;
    var c = contratoDesc.toLowerCase(PT);
    if (c.contains("indetermin")) return "tempo indeterminado";
    if (c.contains("determin")) return "tempo determinado";
    return c;
  }

  /** Cada linha do texto é um parágrafo; a linha do ${descontos} passa à tabela. */
  static String corpoHtml(String corpo, DeclaracaoDados.Recibo recibo) {
    if (corpo == null) return "";
    return corpo.lines()
        .map(String::strip)
        .filter(l -> !l.isEmpty())
        .map(l -> l.equals(MARCA_DESCONTOS) ? tabelaDescontos(recibo) : "<p>" + l + "</p>")
        .collect(Collectors.joining("\n"));
  }

  /** Tabela dos modelos: descontos, total, vencimento líquido e a nota de término de cada empréstimo (a), b)…). */
  static String tabelaDescontos(DeclaracaoDados.Recibo recibo) {
    if (recibo == null || recibo.descontos().isEmpty()) {
      LOGGER.warn("Declaração sem processamento salarial fechado: descontos por apurar.");
      return "<p class=\"aviso\">(Sem processamento salarial fechado: descontos por apurar.)</p>";
    }
    var html = new StringBuilder("<table class=\"descontos\">");
    var notas = new StringBuilder();
    char letra = 'a';
    for (var d : recibo.descontos()) {
      var nota = "";
      if (d.fim() != null) {
        nota = " <b>" + letra + ")</b>";
        notas.append("<p class=\"nota\"><b>").append(letra).append(")</b> Este empréstimo tem seu término a ")
            .append(DATA_TERMINO.format(d.fim())).append(".</p>");
        letra++;
      }
      linha(html, esc(d.descricao()) + nota, valor(d.valor()), "");
    }
    linha(html, "Total dos descontos", valor(recibo.totalDescontos()), "total");
    html.append("<tr><td class=\"liquido\">Vencimento líquido</td><td class=\"pontos\">")
        .append(".".repeat(30)).append("</td><td class=\"valor\"><b>").append(valor(recibo.liquido()))
        .append("</b></td></tr></table>");
    return html.append(notas).toString();
  }

  private static void linha(StringBuilder html, String descricao, String valor, String classe) {
    html.append("<tr><td>").append(descricao).append("</td><td class=\"pontos\">").append(".".repeat(30))
        .append("</td><td class=\"valor ").append(classe).append("\">").append(valor).append("</td></tr>");
  }

  private static String esc(String s) {
    return s == null ? "" : HtmlUtils.htmlEscape(s.strip(), "UTF-8");
  }

  /** Valor da tabela, como nos modelos: "17 541,00". */
  static String valor(BigDecimal v) {
    if (v == null) return "—";
    var s = DecimalFormatSymbols.getInstance(PT);
    s.setGroupingSeparator(' ');
    s.setDecimalSeparator(',');
    return new DecimalFormat("#,##0.00", s).format(v);
  }

  /** Valor no texto, como nos modelos: "148.397$00". */
  static String escudos(BigDecimal v) {
    var s = DecimalFormatSymbols.getInstance(PT);
    s.setGroupingSeparator('.');
    var x = v.setScale(2, RoundingMode.HALF_UP);
    var centavos = x.remainder(BigDecimal.ONE).movePointRight(2).abs().intValue();
    return new DecimalFormat("#,##0", s).format(x.setScale(0, RoundingMode.DOWN)) + "$" + "%02d".formatted(centavos);
  }

  private static String capitalizar(String s) {
    if (s == null || s.isBlank()) return null;
    return Arrays.stream(s.strip().toLowerCase(PT).split("\\s+"))
        .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1))
        .collect(Collectors.joining(" "));
  }
}
