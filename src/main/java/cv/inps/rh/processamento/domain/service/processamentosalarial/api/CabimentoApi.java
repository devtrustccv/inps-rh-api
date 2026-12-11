package cv.inps.rh.processamento.domain.service.processamentosalarial.api;

import com.fasterxml.jackson.databind.JsonNode;
import cv.inps.rh.processamento.application.dto.EstadoCabimentoDTO;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.model.ResultadoCabimento;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Serviços de cabimento do Data Service SIPS_RH (WSO2). Todos os parâmetros seguem como texto e a
 * resposta vem em {@code <servico>_element.<servico>_row}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CabimentoApi {

  private static final String SUCESSO = "200";
  private static final String SUCESSO_ESTORNO = "0";

  private final RestTemplate restTemplate;

  @Value("${cabimento.base.url}")
  private String baseUrl;

  private static HttpHeaders cabecalhos() {
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    return headers;
  }

  private static String texto(JsonNode linha, String campo) {
    return linha.path(campo).asText(null);
  }

  /**
   * O separador decimal depende do NLS da sessão Oracle do serviço.
   */
  private static BigDecimal valor(JsonNode linha, String campo) {
    var texto = texto(linha, campo);
    return StringUtils.hasText(texto) ? new BigDecimal(texto.replace(',', '.')) : null;
  }

  public ResultadoCabimento autorizar(Long cabId, String utilizadorSigof) {
    var linha = chamar("grh_cabimento_despesas_autorizar", Map.of(
        "p_cab_id", cabId.toString(),
        "p_utilizador", utilizadorSigof,
        "p_sessid", "IP"
    ));
    return new ResultadoCabimento(SUCESSO.equals(texto(linha, "o_status")), texto(linha, "o_message"));
  }

  public ResultadoCabimento estornar(Long cabId, String motivo) {
    var linha = chamar("grh_cabimento_estorno", Map.of(
        "p_cab_id", cabId.toString(),
        "p_motivo", motivo
    ));
    return new ResultadoCabimento(SUCESSO_ESTORNO.equals(texto(linha, "o_cod_erro")), texto(linha, "o_msg_erro"));
  }

  public EstadoCabimentoDTO consultarEstado(Long cabId) {
    var linha = chamar("grh_cabimento_estado", Map.of("p_cab_id", cabId.toString()));
    var mensagem = texto(linha, "o_message");
    if (!SUCESSO.equals(texto(linha, "o_status")))
      throw IgrpResponseStatusException.badRequest(
          "O serviço financeiro recusou a consulta do cabimento %d: %s".formatted(cabId, mensagem));

    return new EstadoCabimentoDTO(
        cabId,
        texto(linha, "o_estado"),
        texto(linha, "o_pago"),
        valor(linha, "o_valor_total"),
        valor(linha, "o_valor_pago"),
        texto(linha, "o_data_pagamento"),
        mensagem
    );
  }

  private JsonNode chamar(String servico, Map<String, String> parametros) {
    if (!StringUtils.hasText(baseUrl))
      throw IgrpResponseStatusException.serviceUnavailable("O endereço dos serviços de cabimento não está configurado");

    log.debug("Cabimento request: servico={} parametros={}", servico, parametros);

    JsonNode resposta;
    try {
      resposta = restTemplate.postForObject(
          "%s/%s_api".formatted(baseUrl, servico),
          new HttpEntity<>(Map.of("_post%s_api".formatted(servico), parametros), cabecalhos()),
          JsonNode.class
      );
    } catch (RestClientException exception) {
      log.error("Unable to reach the cabimento service {}", servico, exception);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY, "Não foi possível contactar o serviço financeiro de cabimentos");
    }

    var linhas = resposta == null ? null : resposta.findValue(servico + "_row");
    var linha = linhas != null && linhas.isArray() ? linhas.get(0) : linhas;
    if (linha == null || !linha.isObject()) {
      log.error("Unexpected response from the cabimento service {}: {}", servico, resposta);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY, "O serviço financeiro de cabimentos devolveu uma resposta inesperada");
    }
    return linha;
  }
}
