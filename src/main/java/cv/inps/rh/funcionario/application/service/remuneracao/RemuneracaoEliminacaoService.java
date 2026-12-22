package cv.inps.rh.funcionario.application.service.remuneracao;

import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.service.detalhe.DossierCampos;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.DefPagamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.DefinicaoRemuneracaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TipoMovimentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DefPagamentoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.DefinicaoRemuneracaoEntityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Eliminar rendimento / desconto do dossiê (folha de transações: "Permite Eliminar remunerações /
 * Desconto").
 *
 * <ul>
 *   <li>Pendente (P) ou em correção (C): ainda não foi validado — elimina-se logo (E), com a
 *   validação do registo.</li>
 *   <li>Ativo (A): só se ainda não entrou em folha ({@code DATA_ULTIMO_PROC} vazia) e passa por
 *   validação (pedido de eliminação); sai quando o validador aprovar.</li>
 *   <li>Nunca: o vencimento base (movimento SAL) e os movimentos fixos bloqueados do vínculo
 *   ({@code FLG_BLOQUEAR}) — esses são geridos pelo contrato/carreira.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class RemuneracaoEliminacaoService {

  private static final String MOVIMENTO_VENCIMENTO = "SAL";

  private final DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoEntityRepository;
  private final DefPagamentoEntityRepository defPagamentoEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;
  private final DossierCampos dossierCampos;

  @Transactional
  public SuccessResponseDTO eliminarRendimento(String idFuncionario, String remuneracaoId) {
    var rendimento = definicaoRemuneracaoEntityRepository.findByUuidOrThrow(IdentificadorUnico.from(remuneracaoId).valor());
    garantirDoColaborador(rendimento.getFunId(), idFuncionario, "O rendimento");

    if (rendimento.getEstado() == Estado.P || rendimento.getEstado() == Estado.C) {
      rendimento.setEstado(Estado.E);
      definicaoRemuneracaoEntityRepository.save(rendimento);
      eliminarValidacaoDoRegisto(rendimento.getUuid(), Referencia.RENDIMENTO);
      return new SuccessResponseDTO(true, rendimento.getUuid().toString(), "Rendimento eliminado.", List.of());
    }

    garantirEliminavel(rendimento);
    var funcionario = rendimento.getFunId();
    eliminacaoValidacaoService.pedir(funcionario, funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid()),
        Referencia.RENDIMENTO, rendimento.getId(), rendimento.getUuid(),
        DossierCampos.T_DEF_REMUNERACOES, dossierCampos.rendimento(), rendimento);
    return new SuccessResponseDTO(true, rendimento.getUuid().toString(),
        "Pedido de eliminação enviado para validação.", List.of());
  }

  @Transactional
  public SuccessResponseDTO eliminarDesconto(String idFuncionario, String pagamentoId) {
    var desconto = defPagamentoEntityRepository.findByUuidOrThrow(IdentificadorUnico.from(pagamentoId).valor());
    garantirDoColaborador(desconto.getFunId(), idFuncionario, "O desconto");

    if (desconto.getEstado() == Estado.P || desconto.getEstado() == Estado.C) {
      desconto.setEstado(Estado.E);
      defPagamentoEntityRepository.save(desconto);
      eliminarValidacaoDoRegisto(desconto.getUuid(), Referencia.DESCONTO);
      return new SuccessResponseDTO(true, desconto.getUuid().toString(), "Desconto eliminado.", List.of());
    }

    garantirEliminavel(desconto);
    var funcionario = desconto.getFunId();
    eliminacaoValidacaoService.pedir(funcionario, funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid()),
        Referencia.DESCONTO, desconto.getId(), desconto.getUuid(),
        DossierCampos.T_DEF_PAGAMENTOS, dossierCampos.desconto(), desconto);
    return new SuccessResponseDTO(true, desconto.getUuid().toString(),
        "Pedido de eliminação enviado para validação.", List.of());
  }

  /** Eliminação de rendimento aprovada pelo validador. */
  @Transactional
  public void aplicarEliminacaoRendimento(UUID uuid) {
    var rendimento = definicaoRemuneracaoEntityRepository.findByUuidOrThrow(uuid);
    garantirEliminavel(rendimento);
    rendimento.setEstado(Estado.E);
    definicaoRemuneracaoEntityRepository.save(rendimento);
  }

  /** Eliminação de desconto aprovada pelo validador. */
  @Transactional
  public void aplicarEliminacaoDesconto(UUID uuid) {
    var desconto = defPagamentoEntityRepository.findByUuidOrThrow(uuid);
    garantirEliminavel(desconto);
    desconto.setEstado(Estado.E);
    defPagamentoEntityRepository.save(desconto);
  }

  private void garantirEliminavel(DefinicaoRemuneracaoEntity rendimento) {
    garantirAtivoNaoProcessado(rendimento.getEstado(), rendimento.getDataUltimoProc(), "O rendimento");
    if (Objects.equals(rendimento.getFlgBloquear(), 1) || ehVencimento(rendimento.getTmId())) {
      throw IgrpResponseStatusException.badRequest(
          "O vencimento é gerido pelo contrato/carreira e não pode ser eliminado aqui.");
    }
  }

  private void garantirEliminavel(DefPagamentoEntity desconto) {
    garantirAtivoNaoProcessado(desconto.getEstado(), desconto.getDataUltimoProc(), "O desconto");
    if (Objects.equals(desconto.getFlgBloquear(), 1)) {
      throw IgrpResponseStatusException.badRequest(
          "Este desconto é um movimento fixo do vínculo e não pode ser eliminado aqui.");
    }
  }

  private static void garantirAtivoNaoProcessado(Estado estado, java.time.LocalDate dataUltimoProc, String oque) {
    if (estado != Estado.A) {
      throw IgrpResponseStatusException.badRequest(oque + " já não está ativo e não pode ser eliminado.");
    }
    if (dataUltimoProc != null) {
      throw IgrpResponseStatusException.badRequest(oque + " já foi processado em folha e não pode ser eliminado.");
    }
  }

  private static boolean ehVencimento(TipoMovimentoEntity tm) {
    return tm != null && MOVIMENTO_VENCIMENTO.equalsIgnoreCase(tm.getShortDesc());
  }

  private static void garantirDoColaborador(FuncionarioEntity dono, String idFuncionario, String oque) {
    var funcionarioUuid = IdentificadorUnico.from(idFuncionario).valor();
    if (dono == null || !funcionarioUuid.equals(dono.getUuid())) {
      throw IgrpResponseStatusException.badRequest(oque + " não pertence a este colaborador.");
    }
  }

  /** O registo ainda não validado leva consigo a validação do registo (pendente ou em correção). */
  private void eliminarValidacaoDoRegisto(UUID referenciaUuid, Referencia referencia) {
    for (var estado : List.of(Estado.P, Estado.C)) {
      funcionarioRules.getValidacaoByReferenciaUuid(referenciaUuid, estado, TipoAcao.INSERT, referencia)
          .ifPresent(v -> v.setEstado(Estado.E));
    }
  }
}
