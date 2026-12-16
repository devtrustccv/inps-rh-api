package cv.inps.rh.shared.infrastructure.services.cabimento;

import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.cabimento.LinhaCabimento;
import cv.inps.rh.shared.domain.service.cabimento.LoteCabimento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WsoCabimentoAdapterTest {

  private static final String BASE_URL = "http://wso2.test/services/SIPS_RH";

  private WsoCabimentoAdapter api;
  private MockRestServiceServer server;

  @BeforeEach
  void setUp() {
    var restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    api = new WsoCabimentoAdapter(restTemplate);
    ReflectionTestUtils.setField(api, "baseUrl", BASE_URL);
  }

  @Test
  void criaOLoteComAsLinhasSerializadasELeOsCabimentosDeCadaLinha() {
    // Resposta real do 3sbdev (09/12/2026): números do Oracle com ponto final ("1000.").
    responder("grh_cabimento_despesas_api", """
        {"_postgrh_cabimento_despesas_api": {"p_tipo_codigo": "AJUDA_CUSTO",
          "p_linhas": "[{\\"montante\\":1000,\\"nif\\":\\"118600656\\"},{\\"montante\\":1100.5,\\"nif\\":\\"122220030\\",\\"cc_id\\":100007805,\\"data_mov\\":\\"08-12-2026\\",\\"descritivo\\":\\"Ajuda\\"}]"}}
        """, """
        {"grh_cabimento_despesas_element": {"grh_cabimento_despesas_row": [{
          "o_status": "200", "o_message": "Lote criado com sucesso: 2 cabimento(s).", "o_cab_id": null,
          "o_lote_uuid": "62337b9f12330362e0630100007f8b1b",
          "o_resultado": "{\\"lote_uuid\\":\\"62337b9f\\",\\"linhas\\":[{\\"linha\\":1,\\"nif\\":\\"118600656\\",\\"montante\\":1000.,\\"cc_id\\":100007805,\\"cab_id\\":4495842,\\"referencia\\":\\"AJC-62337b9f-1\\",\\"estado\\":\\"S\\",\\"status\\":200,\\"mensagem\\":\\"OK\\"},{\\"linha\\":2,\\"montante\\":1100.5,\\"cc_id\\":100007805,\\"cab_id\\":4495843,\\"referencia\\":\\"AJC-62337b9f-2\\",\\"estado\\":\\"S\\",\\"status\\":200,\\"mensagem\\":\\"OK\\"}]}"
        }]}}
        """);

    var lote = api.criar("AJUDA_CUSTO", List.of(
        LinhaCabimento.porNif(new BigDecimal("1000"), "118600656"),
        new LinhaCabimento(new BigDecimal("1100.5"), "122220030", " ", null, 100007805L,
            LocalDate.of(2026, 12, 8), "Ajuda", null, null, null)));

    assertThat(lote.sucesso()).isTrue();
    assertThat(lote.loteUuid()).isEqualTo("62337b9f12330362e0630100007f8b1b");
    assertThat(lote.linhas()).extracting(LoteCabimento.Linha::cabId).containsExactly(4495842L, 4495843L);
    assertThat(lote.linhas().getFirst().referencia()).isEqualTo("AJC-62337b9f-1");
    server.verify();
  }

  @Test
  void devolveARecusaDoLoteSemLinhas() {
    responder("grh_cabimento_despesas_api", "{}", """
        {"grh_cabimento_despesas_element": {"grh_cabimento_despesas_row": [{
          "o_status": "404", "o_message": "Tipo de cabimento inexistente, inativo ou fora da vigencia.",
          "o_cab_id": null, "o_lote_uuid": "621e9ad0", "o_resultado": null}]}}
        """);

    var lote = api.criar("XPTO", List.of(LinhaCabimento.porNif(BigDecimal.TEN, "1")));

    assertThat(lote.sucesso()).isFalse();
    assertThat(lote.status()).isEqualTo("404");
    assertThat(lote.mensagem()).startsWith("Tipo de cabimento inexistente");
    assertThat(lote.linhas()).isEmpty();
  }

  @Test
  void recusaLoteVazioOuComMaisDe50LinhasSemChamarOServico() {
    var linha = LinhaCabimento.porNif(BigDecimal.ONE, "1");
    assertThatThrownBy(() -> api.criar("AJUDA_CUSTO", List.of())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> api.criar("AJUDA_CUSTO", Collections.nCopies(51, linha)))
        .isInstanceOf(IllegalArgumentException.class);
    server.verify();
  }

  @Test
  void autorizaComOContratoDoServico() {
    responder("grh_cabimento_despesas_autorizar_api", """
        {"_postgrh_cabimento_despesas_autorizar_api":
          {"p_cab_id": "4494603", "p_utilizador": "100176", "p_sessid": "IP"}}
        """, """
        {"grh_cabimento_despesas_autorizar_element": {"grh_cabimento_despesas_autorizar_row": [
          {"o_status": "200", "o_message": "OK"}]}}
        """);

    assertThat(api.autorizar(4494603L, "100176").sucesso()).isTrue();
    server.verify();
  }

  @Test
  void estornaComSucessoQuandoOCodigoDeErroEZero() {
    responder("grh_cabimento_estorno_api", """
        {"_postgrh_cabimento_estorno_api": {"p_cab_id": "4494603", "p_motivo": "Cancelado"}}
        """, """
        {"grh_cabimento_estorno_element": {"grh_cabimento_estorno_row": [
          {"o_estorno": "1", "o_novo_cab_id": "2", "o_cod_erro": "0", "o_msg_erro": null}]}}
        """);

    assertThat(api.estornar(4494603L, "Cancelado").sucesso()).isTrue();
    server.verify();
  }

  @Test
  void devolveAMensagemQuandoOEstornoERecusado() {
    responder("grh_cabimento_estorno_api", "{}", """
        {"grh_cabimento_estorno_element": {"grh_cabimento_estorno_row": [
          {"o_estorno": null, "o_cod_erro": "-20436", "o_msg_erro": "reconciliado"}]}}
        """);

    var resultado = api.estornar(1L, "Cancelado");

    assertThat(resultado.sucesso()).isFalse();
    assertThat(resultado.mensagem()).isEqualTo("reconciliado");
  }

  @Test
  void consultaOEstadoDoPagamento() {
    responder("grh_cabimento_estado_api", """
        {"_postgrh_cabimento_estado_api": {"p_cab_id": "4494603"}}
        """, """
        {"grh_cabimento_estado_element": {"grh_cabimento_estado_row": [
          {"o_estado": "PAGO", "o_pago": "S", "o_valor_total": "1000,5", "o_valor_pago": "1000.5",
           "o_data_pagamento": "2026-12-04T14:30:00", "o_status": "200", "o_message": "Pago"}]}}
        """);

    var estado = api.consultarEstado(4494603L);

    assertThat(estado.pago()).isEqualTo("S");
    assertThat(estado.valorTotal()).isEqualByComparingTo("1000.5");
    assertThat(estado.valorPago()).isEqualByComparingTo("1000.5");
  }

  @Test
  void respondeBadGatewayQuandoNaoHaLinhaDeResposta() {
    responder("grh_cabimento_estado_api", "{}", "{\"Fault\": {\"faultcode\": \"x\"}}");

    assertBadGateway();
  }

  @Test
  void respondeBadGatewayQuandoOServicoFalha() {
    server.expect(requestTo(BASE_URL + "/grh_cabimento_estado_api")).andRespond(withServerError());

    assertBadGateway();
  }

  private void assertBadGateway() {
    assertThatThrownBy(() -> api.consultarEstado(1L))
        .isInstanceOfSatisfying(IgrpResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
  }

  private void responder(String servico, String pedido, String resposta) {
    server.expect(requestTo(BASE_URL + "/" + servico))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json(pedido))
        .andRespond(withSuccess(resposta, MediaType.APPLICATION_JSON));
  }
}
