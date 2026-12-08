package cv.inps.rh.funcionario.infrastructure.services;

import cv.inps.rh.shared.util.PdfGenerator;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeclaracaoReportServiceImplTest {

  private static final DeclaracaoDados.Recibo RECIBO = new DeclaracaoDados.Recibo(
      new BigDecimal("134600"), new BigDecimal("79813"),
      List.of(new DeclaracaoDados.Desconto("Imposto Único s/Rendimentos", new BigDecimal("17541"), null),
          new DeclaracaoDados.Desconto("Previdência Social", new BigDecimal("11441"), null),
          new DeclaracaoDados.Desconto("Retenção de Aquisição de Viatura", new BigDecimal("23601"), LocalDate.of(2026, 7, 31)),
          new DeclaracaoDados.Desconto("Seguro Obrigatório Automóvel", new BigDecimal("2204"), null)));

  @Test
  void formatosComoNosModelos() {
    assertThat(DeclaracaoReportServiceImpl.escudos(new BigDecimal("148397"))).isEqualTo("148.397$00");
    assertThat(DeclaracaoReportServiceImpl.valor(new BigDecimal("17541"))).isEqualTo("17 541,00");
    assertThat(DeclaracaoReportServiceImpl.tipoContrato("Contrato Determinado")).isEqualTo("tempo determinado");
    assertThat(DeclaracaoReportServiceImpl.tipoContrato("Contrato Indeterminado")).isEqualTo("tempo indeterminado");
    assertThat(RECIBO.totalDescontos()).isEqualByComparingTo("54787");
    assertThat(DeclaracaoDados.descricao("IUR", "Reten  o Iur - (Pessoal INPS)")).isEqualTo("Imposto Único s/Rendimentos");
    assertThat(DeclaracaoDados.descricao("INPS", "Reten  o Previdencia Social")).isEqualTo("Previdência Social");
    assertThat(DeclaracaoDados.descricao("SEG", "Seguro Obrigatório Automóvel")).isEqualTo("Seguro Obrigatório Automóvel");
  }

  @Test
  void descontosEntramNoLugarDoMarcadorComNotaDoEmprestimo() {
    var html = DeclaracaoReportServiceImpl.corpoHtml("Texto antes:\nDECLARACAO_TABELA_DESCONTOS\nTexto depois.", RECIBO);
    assertThat(html).startsWith("<p>Texto antes:</p>").contains("<table class=\"descontos\">")
        .contains("Retenção de Aquisição de Viatura <b>a)</b>")
        .contains("<b>a)</b> Este empréstimo tem seu término a 31-07-2026.")
        .contains("54 787,00").endsWith("<p>Texto depois.</p>");
    assertThat(DeclaracaoReportServiceImpl.corpoHtml("X\nDECLARACAO_TABELA_DESCONTOS", null)).contains("descontos por apurar");
  }

  /** PDF de exemplo: {@code mvn test -Dtest=DeclaracaoReportServiceImplTest -Ddeclaracao.out=<pasta>}. */
  @Test
  void templateGeraPdf() throws Exception {
    var resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix("templates/");
    resolver.setSuffix(".html");
    resolver.setCharacterEncoding("UTF-8");
    var engine = new SpringTemplateEngine();
    engine.setTemplateResolver(resolver);

    var corpo = DeclaracaoReportServiceImpl.corpoHtml("""
        Para pedido de crédito habitação, declara-se que o(a) Sr.(a). <b>Ana Maria Lopes</b> pertence ao quadro de pessoal desta Instituição, com contrato por tempo indeterminado, e aufere o vencimento ilíquido mensal na categoria de 134.600$00 (<i>cento e trinta e quatro mil e seiscentos escudos</i>), dos quais são deduzidos os descontos seguintes:
        DECLARACAO_TABELA_DESCONTOS
        Informa-se ainda que o(a) mesmo(a) não tem processo disciplinar pendente com o INPS.
        Por ser verdade e nos ter sido solicitada, mandou-se passar a presente declaração que vai assinada e autenticada com o carimbo em uso nesta Instituição.
        """, RECIBO);
    var data = new HashMap<String, Object>();
    data.put("titulo", "DECLARAÇÃO");
    data.put("corpo", corpo);
    data.put("dataEmissao", "8 de dezembro de 2026");
    data.put("signatario", "Tatiana Delgado Barbosa");
    data.put("signatarioCargo", List.of("Diretora"));
    data.put("numero", "15/DARH/2026");
    data.put("watermark", Boolean.getBoolean("declaracao.watermark"));

    var pdf = new PdfGenerator(engine).generate("declaracao/declaracao", data);
    assertThat(pdf).isNotEmpty();
    var out = System.getProperty("declaracao.out");
    if (out != null) Files.write(Path.of(out, "declaracao_exemplo.pdf"), pdf);
  }
}
