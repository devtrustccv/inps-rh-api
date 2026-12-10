package cv.inps.rh.funcionario.application.service;

import cv.inps.rh.funcionario.application.dto.SubsidioReqDTO;
import cv.inps.rh.funcionario.infrastructure.mappers.DefinicaoRemuneracaoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.DefPagamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.DefinicaoRemuneracaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TipoMovimentoEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Novo Contrato com 2 vencimentos históricos 'A' do mesmo tipo (Gestão Laboral fechou o antigo por
 * data, mantendo-o 'A', num tiprel mais antigo do contrato anterior): o sync da validação não os pode
 * acusar de duplicados nem mexer-lhes.
 */
class ValidarContratoExclusaoDefsTest {

  private static final long TM_VENCIMENTO = 1682L;
  private static final long TM_SUBSIDIO = 11860L;

  private final EntityManager em = mock(EntityManager.class);
  private final DefinicaoRemuneracaoMapper mapper = new DefinicaoRemuneracaoMapper(null, null, em);

  {
    when(em.getReference(eq(TipoMovimentoEntity.class), anyLong()))
        .thenAnswer(i -> tm(i.getArgument(1)));
  }

  @Test
  void historicoAtivoDuplicadoAcusaSemExclusao() {
    var fun = funcionarioComHistorico();
    assertThatThrownBy(() -> mapper.syncRemuneracoes(fun.getDefinicoesRenumeracoes(),
        List.of(subsidioDto(43L)), fun, Set.of(TM_VENCIMENTO)))
        .isInstanceOf(IgrpResponseStatusException.class)
        .hasMessageContaining("aparece mais de uma vez");
  }

  @Test
  void exclusaoDeixaSoOsDoContratoNovoESyncPassa() {
    var fun = funcionarioComHistorico();
    var antigos = new ArrayList<>(fun.getDefinicoesRenumeracoes().subList(0, 2));

    ValidarContratoService.excluirDefsAtivosDaColecao(fun);

    assertThat(fun.getDefinicoesRenumeracoes()).extracting(DefinicaoRemuneracaoEntity::getId)
        .containsExactly(26L, 43L);
    assertThat(fun.getDefinicoesPagamentos()).extracting(DefPagamentoEntity::getId).containsExactly(51L);

    var res = mapper.syncRemuneracoes(fun.getDefinicoesRenumeracoes(),
        List.of(subsidioDto(43L)), fun, Set.of(TM_VENCIMENTO));
    assertThat(res).extracting(DefinicaoRemuneracaoEntity::getEstado).containsExactly(Estado.I, Estado.P);
    // O histórico não foi tocado (nem eliminado, nem inativado).
    assertThat(antigos).allMatch(r -> r.getEstado() == Estado.A);
  }

  @Test
  void subsidioRepetidoNoContratoNovoContinuaAcusado() {
    var fun = funcionarioComHistorico();
    ValidarContratoService.excluirDefsAtivosDaColecao(fun);
    fun.getDefinicoesRenumeracoes().add(rem(44L, TM_SUBSIDIO, Estado.P));
    assertThatThrownBy(() -> mapper.syncRemuneracoes(fun.getDefinicoesRenumeracoes(),
        List.of(subsidioDto(43L), subsidioDto(44L)), fun, Set.of(TM_VENCIMENTO)))
        .isInstanceOf(IgrpResponseStatusException.class)
        .hasMessageContaining("Subsidio De Produtividade");
  }

  private static FuncionarioEntity funcionarioComHistorico() {
    var fun = new FuncionarioEntity();
    fun.setDefinicoesRenumeracoes(new ArrayList<>(List.of(
        rem(23L, TM_VENCIMENTO, Estado.A),   // vencimento inicial, fechado por data
        rem(25L, TM_VENCIMENTO, Estado.A),   // vencimento da Gestão Laboral
        rem(26L, TM_VENCIMENTO, Estado.I),   // contrato desativado
        rem(43L, TM_SUBSIDIO, Estado.P))));  // subsídio do Novo Contrato
    var pagAntigo = new DefPagamentoEntity();
    pagAntigo.setId(50L);
    pagAntigo.setEstado(Estado.A);
    var pagNovo = new DefPagamentoEntity();
    pagNovo.setId(51L);
    pagNovo.setEstado(Estado.P);
    fun.setDefinicoesPagamentos(new ArrayList<>(List.of(pagAntigo, pagNovo)));
    return fun;
  }

  private static DefinicaoRemuneracaoEntity rem(long id, long tmId, Estado estado) {
    var r = new DefinicaoRemuneracaoEntity();
    r.setId(id);
    r.setTmId(tm(tmId));
    r.setEstado(estado);
    r.setValor(BigDecimal.TEN);
    return r;
  }

  private static TipoMovimentoEntity tm(long id) {
    var t = new TipoMovimentoEntity();
    t.setId(id);
    t.setDescricao(id == TM_VENCIMENTO ? "Vencimento Pessoal Contratado" : "Subsidio De Produtividade");
    return t;
  }

  private static SubsidioReqDTO subsidioDto(long id) {
    var s = new SubsidioReqDTO();
    s.setId(id);
    s.setTipoSubsidioId(TM_SUBSIDIO);
    s.setValor(BigDecimal.TEN);
    return s;
  }
}
