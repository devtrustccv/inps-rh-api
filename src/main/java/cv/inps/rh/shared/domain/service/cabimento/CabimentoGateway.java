package cv.inps.rh.shared.domain.service.cabimento;

import java.util.List;

/**
 * Porta para os serviços de cabimento de despesas do financeiro (SIGOF). Quem precisa de cabimentar
 * (processamento salarial, missão de serviço) depende só desta interface; o protocolo do serviço
 * externo fica no adapter, em {@code shared.infrastructure.services.cabimento}.
 *
 * <p>Sequência: {@link #criar} → {@link #autorizar} → {@link #consultarEstado}; {@link #estornar}
 * anula enquanto nada estiver reconciliado com o banco.
 */
public interface CabimentoGateway {

  /**
   * Cria 1 a 50 cabimentos do tipo indicado (ex.: AJUDA_CUSTO). O lote é tudo ou nada: com uma
   * linha recusada nenhum cabimento é criado. Uma recusa volta em {@link LoteCabimento#sucesso()}.
   */
  LoteCabimento criar(String tipoCodigo, List<LinhaCabimento> linhas);

  /** Autoriza um cabimento; o utilizador é o id SIGOF de quem autoriza (≠ de quem criou). */
  ResultadoCabimento autorizar(Long cabId, String utilizadorSigof);

  /** Anula um cabimento; motivo até 100 caracteres. */
  ResultadoCabimento estornar(Long cabId, String motivo);

  EstadoCabimento consultarEstado(Long cabId);
}
