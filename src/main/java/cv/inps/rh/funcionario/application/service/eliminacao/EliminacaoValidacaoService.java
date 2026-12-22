package cv.inps.rh.funcionario.application.service.eliminacao;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.detalhe.Campos;
import cv.inps.rh.shared.application.detalhe.DetalheAlteracoes;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.ValidacaoEntityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;

/**
 * Pedido de eliminação de um registo do dossiê já validado (folha de transações: "elimina caso não
 * tenha sido processado. Passa para validação novamente").
 *
 * <p>O registo continua ativo enquanto o pedido está pendente: é criada uma validação
 * {@code DELETE} em P, com o detalhe congelado (os valores do registo como "antes", nada como
 * "depois"). O validador aprova (SIM: o {@link EliminacaoRegisto} da referência elimina o registo)
 * ou rejeita (NAO: o registo fica como estava). Registos ainda pendentes ou em correção não passam
 * por aqui: esses eliminam-se logo no serviço de cada um.</p>
 */
@Service
@RequiredArgsConstructor
public class EliminacaoValidacaoService {

  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final DetalheAlteracoes detalheAlteracoes;
  // ObjectProvider: as implementações usam este serviço para criar o pedido — resolvê-las só ao
  // validar evita o ciclo na injeção por construtor.
  private final ObjectProvider<EliminacaoRegisto> registos;

  public boolean temEliminacaoPendente(UUID referenciaUuid, Referencia referencia) {
    return funcionarioRules.getValidacaoPendenteByReferenciaUuid(referenciaUuid, TipoAcao.DELETE, referencia).isPresent();
  }

  /** Bloqueia editar/eliminar de novo um registo que já tem um pedido de eliminação por validar. */
  public void garantirSemEliminacaoPendente(UUID referenciaUuid, Referencia referencia) {
    if (temEliminacaoPendente(referenciaUuid, referencia)) {
      throw IgrpResponseStatusException.badRequest(
          "Este registo tem um pedido de eliminação pendente de validação. Aguarde a decisão do validador.");
    }
  }

  /**
   * Cria o pedido de eliminação (validação DELETE em P) com o detalhe do registo congelado.
   *
   * @param tabela tabela do registo, para a grelha "Detalhe de alterações" (constantes de DossierCampos)
   */
  @Transactional
  public <T> ValidacaoEntity pedir(FuncionarioEntity funcionario, TiposRelacionamentoEntity tiprel,
                                   Referencia referencia, Long referenciaId, UUID referenciaUuid,
                                   String tabela, Campos<T> campos, T registo) {
    garantirSemEliminacaoPendente(referenciaUuid, referencia);

    var validacao = new ValidacaoEntity();
    validacao.setTipoAccao(TipoAcao.DELETE.name());
    validacao.setReferenciaName(referencia.name());
    validacao.setReferenciaId(referenciaId);
    validacao.setReferenciaUuid(referenciaUuid);
    validacao.setTiprelId(tiprel);
    validacao.setEstado(Estado.P);
    validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
    validacao.setFunId(funcionario);
    validacao = validacaoEntityRepository.save(validacao);

    // O "antes" é o registo tal como está; o "depois" não existe — a grelha mostra o que vai sair.
    detalheAlteracoes.congelar(validacao, tabela, campos,
        detalheAlteracoes.capturar(campos, registo), detalheAlteracoes.capturar(campos, null));
    return validacao;
  }

  /** Pedidos de eliminação por decidir de uma referência, para as listas marcarem esses registos. */
  public List<ValidacaoEntity> pendentes(Referencia referencia) {
    return validacaoEntityRepository
        .findAllByReferenciaNameAndTipoAccaoAndEstado(referencia.name(), TipoAcao.DELETE.name(), Estado.P);
  }

  /** Decisão do validador sobre um pedido de eliminação: SIM elimina o registo, NAO mantém-no. */
  @Transactional
  public SuccessResponseDTO validar(String idValidacao, String validar, String obs) {
    var validacao = validacaoEntityRepository.findByUuidOrThrow(IdentificadorUnico.from(idValidacao).valor());
    if (!TipoAcao.DELETE.name().equals(validacao.getTipoAccao())) {
      throw IgrpResponseStatusException.badRequest("Esta validação não é um pedido de eliminação.");
    }
    if (validacao.getEstado() != Estado.P) {
      throw IgrpResponseStatusException.badRequest("Este pedido de eliminação já foi decidido.");
    }

    boolean aprovar;
    if (EstadoValidacao.SIM.name().equals(validar)) {
      aprovar = true;
    } else if (EstadoValidacao.NAO.name().equals(validar)) {
      aprovar = false;
    } else {
      throw IgrpResponseStatusException.badRequest("Indique SIM (eliminar) ou NAO (manter o registo).");
    }

    if (aprovar) {
      registoDe(validacao.getReferenciaName()).aplicarEliminacao(validacao.getReferenciaUuid());
    }
    validacao.setEstado(aprovar ? Estado.A : Estado.I);
    if (StringUtils.hasText(obs)) {
      validacao.setObs(obs.trim());
    }
    validacaoEntityRepository.save(validacao);

    return new SuccessResponseDTO(true, validacao.getUuid().toString(),
        aprovar ? "Eliminação aprovada. O registo foi eliminado." : "Eliminação rejeitada. O registo mantém-se.",
        List.of());
  }

  private EliminacaoRegisto registoDe(String referenciaName) {
    return registos.orderedStream()
        .filter(r -> r.referencia().name().equals(referenciaName))
        .findFirst()
        .orElseThrow(() -> IgrpResponseStatusException.badRequest(
            "Eliminação de " + referenciaName + " ainda não é suportada."));
  }
}
