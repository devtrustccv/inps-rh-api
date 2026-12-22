package cv.inps.rh.shared.domain.service.eliminacao;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.ValidacaoEntityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pedido de eliminação de um registo já validado (folha de transações: "Eliminar ... Deve passar por
 * validação").
 *
 * <p>O registo continua ativo enquanto o pedido está pendente: fica só uma validação {@code DELETE}
 * em P. O validador aprova (SIM: a {@link EliminacaoPorValidacao} da referência elimina o registo)
 * ou rejeita (NAO: o registo fica como estava). Registos ainda pendentes ou em correção não passam
 * por aqui: esses eliminam-se logo no serviço de cada um.</p>
 */
@Service
@RequiredArgsConstructor
public class PedidoEliminacaoService {

  private static final String SIM = "SIM";
  private static final String NAO = "NAO";

  private final ValidacaoEntityRepository validacaoEntityRepository;
  // ObjectProvider: as implementações usam este serviço para criar o pedido — resolvê-las só ao
  // decidir evita o ciclo na injeção por construtor.
  private final ObjectProvider<EliminacaoPorValidacao> registos;

  public boolean temPendente(UUID referenciaUuid, Referencia referencia) {
    return validacaoEntityRepository.findByReferenciaUuidAndEstadoAndTipoAccaoAndReferenciaName(
        referenciaUuid, Estado.P, TipoAcao.DELETE.name(), referencia.name()).isPresent();
  }

  /** Bloqueia editar, validar ou eliminar de novo um registo com um pedido de eliminação por decidir. */
  public void garantirSemPendente(UUID referenciaUuid, Referencia referencia) {
    if (referenciaUuid != null && temPendente(referenciaUuid, referencia))
      throw IgrpResponseStatusException.badRequest(
          "Este registo tem um pedido de eliminação pendente de validação. Aguarde a decisão do validador.");
  }

  /** Cria o pedido de eliminação (validação DELETE em P). */
  @Transactional
  public ValidacaoEntity pedir(FuncionarioEntity funcionario, TiposRelacionamentoEntity tiprel,
                               Referencia referencia, Long referenciaId, UUID referenciaUuid) {
    garantirSemPendente(referenciaUuid, referencia);

    var validacao = new ValidacaoEntity();
    validacao.setTipoAccao(TipoAcao.DELETE.name());
    validacao.setReferenciaName(referencia.name());
    validacao.setReferenciaId(referenciaId);
    validacao.setReferenciaUuid(referenciaUuid);
    validacao.setFunId(funcionario);
    validacao.setTiprelId(tiprel);
    validacao.setEstado(Estado.P);
    validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
    return validacaoEntityRepository.save(validacao);
  }

  /** Pedidos de eliminação por decidir de uma referência: registo → validação, para as listas. */
  public List<Map<String, String>> pendentes(String referencia) {
    var ref = Referencia.fromString(referencia)
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Referência inválida: " + referencia));
    return validacaoEntityRepository
        .findAllByReferenciaNameAndTipoAccaoAndEstado(ref.name(), TipoAcao.DELETE.name(), Estado.P)
        .stream()
        .filter(v -> v.getReferenciaUuid() != null && v.getUuid() != null)
        .map(v -> {
          Map<String, String> linha = new HashMap<>();
          linha.put("referenciaUuid", v.getReferenciaUuid().toString());
          linha.put("validacaoId", v.getUuid().toString());
          return linha;
        })
        .toList();
  }

  /** Decisão do validador: SIM elimina o registo, NAO mantém-no. */
  @Transactional
  public Map<String, ?> decidir(String validacaoId, String validar, String obs) {
    UUID uuid;
    try {
      uuid = UUID.fromString(validacaoId);
    } catch (IllegalArgumentException | NullPointerException e) {
      throw IgrpResponseStatusException.badRequest("Identificador do pedido de eliminação inválido.");
    }
    var validacao = validacaoEntityRepository.findByUuidOrThrow(uuid);
    if (!TipoAcao.DELETE.name().equals(validacao.getTipoAccao()))
      throw IgrpResponseStatusException.badRequest("Esta validação não é um pedido de eliminação.");
    if (validacao.getEstado() != Estado.P)
      throw IgrpResponseStatusException.badRequest("Este pedido de eliminação já foi decidido.");

    boolean aprovar;
    if (SIM.equals(validar))
      aprovar = true;
    else if (NAO.equals(validar))
      aprovar = false;
    else
      throw IgrpResponseStatusException.badRequest("Indique SIM (eliminar) ou NAO (manter o registo).");

    if (aprovar)
      registoDe(validacao.getReferenciaName()).aplicarEliminacao(validacao.getReferenciaUuid());

    validacao.setEstado(aprovar ? Estado.A : Estado.I);
    if (StringUtils.hasText(obs))
      validacao.setObs(obs.trim());
    validacaoEntityRepository.save(validacao);

    Map<String, Object> resp = new HashMap<>();
    resp.put("validacaoId", validacao.getUuid().toString());
    resp.put("estado", validacao.getEstado().name());
    resp.put("mensagem", aprovar
        ? "Eliminação aprovada. O registo foi eliminado."
        : "Eliminação rejeitada. O registo mantém-se.");
    return resp;
  }

  /** Resposta comum dos "Eliminar": diz se o registo saiu logo ou se ficou um pedido para validar. */
  public static Map<String, ?> resposta(boolean eliminadoLogo, UUID referenciaUuid, ValidacaoEntity pedido) {
    Map<String, Object> resp = new HashMap<>();
    resp.put("id", referenciaUuid != null ? referenciaUuid.toString() : null);
    resp.put("eliminado", eliminadoLogo);
    if (pedido != null && pedido.getUuid() != null)
      resp.put("validacaoId", pedido.getUuid().toString());
    resp.put("mensagem", eliminadoLogo
        ? "Registo eliminado."
        : "Pedido de eliminação enviado para validação.");
    return resp;
  }

  private EliminacaoPorValidacao registoDe(String referenciaName) {
    return registos.orderedStream()
        .filter(r -> r.referencia().name().equals(referenciaName))
        .findFirst()
        .orElseThrow(() -> IgrpResponseStatusException.badRequest(
            "Eliminação de " + referenciaName + " ainda não é suportada."));
  }
}
