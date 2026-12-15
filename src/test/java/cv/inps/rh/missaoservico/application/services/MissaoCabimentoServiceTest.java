package cv.inps.rh.missaoservico.application.services;

import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.cabimento.CabimentoGateway;
import cv.inps.rh.shared.domain.service.cabimento.LinhaCabimento;
import cv.inps.rh.shared.domain.service.cabimento.LoteCabimento;
import cv.inps.rh.shared.domain.service.cabimento.ResultadoCabimento;
import cv.inps.rh.shared.domain.service.cabimento.EstadoCabimento;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaDetEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoProcessoEntityRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MissaoCabimentoServiceTest {

  private final CabimentoGateway gateway = mock(CabimentoGateway.class);
  private final MissaoLogisticaEntityRepository logisticaRepo = mock(MissaoLogisticaEntityRepository.class);
  private final MissaoLogisticaDetEntityRepository detRepo = mock(MissaoLogisticaDetEntityRepository.class);

  private MissaoCabimentoService service(boolean ativo) {
    return new MissaoCabimentoService(gateway, logisticaRepo, detRepo, mock(MissaoProcessoEntityRepository.class),
        new TransactionTemplate(mock(org.springframework.transaction.PlatformTransactionManager.class)), ativo);
  }

  @Test
  void cabimentaAAjudaDeCustoPeloNifDoColaboradorEGravaOCabId() {
    var processo = processo("AJUDA_CUSTO");
    var l1 = linha(1L, "1000");
    var l2 = linha(2L, "1100.50");
    var jaCabimentada = linha(3L, "50");
    jaCabimentada.setCabId(99L);
    jaCabimentada.setEstadoCabimento("CABIMENTADO");
    when(logisticaRepo.findAllByMissaoProcessoId_IdOrderByIdAsc(10L)).thenReturn(List.of(l1, l2, jaCabimentada));
    when(detRepo.findAllByMissaoLogistId_IdIn(List.of(1L, 2L))).thenReturn(List.of(det(l1, 118600656L), det(l2, 122220030L)));
    when(gateway.criar(eq("AJUDA_CUSTO"), anyList())).thenReturn(new LoteCabimento("200", "OK", "lote", List.of(
        new LoteCabimento.Linha(1, 4495842L, "AJC-1", 100007805L, "S", "OK"),
        new LoteCabimento.Linha(2, 4495843L, "AJC-2", 100007805L, "S", "OK"))));

    service(true).cabimentarPendentes(processo);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<LinhaCabimento>> pedido = ArgumentCaptor.forClass(List.class);
    verify(gateway).criar(eq("AJUDA_CUSTO"), pedido.capture());
    assertThat(pedido.getValue()).extracting(LinhaCabimento::nif).containsExactly("118600656", "122220030");
    assertThat(pedido.getValue()).extracting(LinhaCabimento::montante)
        .containsExactly(new BigDecimal("1000"), new BigDecimal("1100.50"));
    assertThat(pedido.getValue().getFirst().descritivo()).isEqualTo("Ajuda de custo de Missão de serviço numero 19/2026");
    assertThat(pedido.getValue().getFirst().ccId()).isNull();
    // Referência nossa (a do serviço repete-se em pedidos seguidos — ORA-00001)
    assertThat(pedido.getValue()).extracting(LinhaCabimento::numeroMov)
        .allMatch(r -> r.matches("MIS19/26-[12]-\\d{8}"));

    assertThat(l1.getCabId()).isEqualTo(4495842L);
    assertThat(l2.getCabId()).isEqualTo(4495843L);
    assertThat(l1.getEstadoCabimento()).isEqualTo("CABIMENTADO");
    verify(logisticaRepo).saveAllAndFlush(List.of(l1, l2));
  }

  @Test
  void recusaDoServicoDa400ENaoGravaNada() {
    var processo = processo("AJUDA_CUSTO");
    var l1 = linha(1L, "1000");
    when(logisticaRepo.findAllByMissaoProcessoId_IdOrderByIdAsc(10L)).thenReturn(List.of(l1));
    when(detRepo.findAllByMissaoLogistId_IdIn(List.of(1L))).thenReturn(List.of(det(l1, 118600656L)));
    when(gateway.criar(any(), anyList())).thenReturn(
        new LoteCabimento("422", "Disponibilidade insuficiente para a soma do lote.", "lote", List.of()));

    assertThatThrownBy(() -> service(true).cabimentarPendentes(processo))
        .isInstanceOf(IgrpResponseStatusException.class)
        .hasMessageContaining("Disponibilidade insuficiente");
    assertThat(l1.getCabId()).isNull();
    assertThat(l1.getEstadoCabimento()).isNull();
    verify(logisticaRepo, never()).saveAllAndFlush(anyList());
  }

  @Test
  void colaboradorSemNifNaoChamaOServico() {
    var processo = processo("AJUDA_CUSTO");
    var l1 = linha(1L, "1000");
    when(logisticaRepo.findAllByMissaoProcessoId_IdOrderByIdAsc(10L)).thenReturn(List.of(l1));
    when(detRepo.findAllByMissaoLogistId_IdIn(List.of(1L))).thenReturn(List.of(det(l1, null)));

    assertThatThrownBy(() -> service(true).cabimentarPendentes(processo))
        .isInstanceOf(IgrpResponseStatusException.class)
        .hasMessageContaining("sem NIF");
    verifyNoInteractions(gateway);
  }

  @Test
  void naoCabimentaComOServicoDesligadoNemProcessosSemTipoDefinido() {
    assertThat(service(false).cabimentaPeloServico(processo("AJUDA_CUSTO"))).isFalse();
    assertThat(service(true).cabimentaPeloServico(processo("BILHETE_PASSAGEM"))).isFalse();
    assertThat(service(true).cabimentaPeloServico(processo("ALOJAMENTO"))).isFalse();
    assertThat(service(true).cabimentaPeloServico(processo("SEGURO_VIAGEM"))).isFalse();

    service(true).cabimentarPendentes(processo("BILHETE_PASSAGEM"));
    service(false).cabimentarPendentes(processo("AJUDA_CUSTO"));
    verifyNoInteractions(gateway, logisticaRepo);
  }

  @Test
  void cancelarEstornaOsCabimentosDoServicoEMarcaAnulado() {
    var missaoUuid = UUID.randomUUID();
    var cab = linha(1L, "1000");
    cab.setCabId(4495867L);
    cab.setEstadoCabimento("CABIMENTADO");
    cab.setMissaoProcessoId(processo("AJUDA_CUSTO"));
    var manual = linha(2L, "500");
    manual.setCabId(777L);
    manual.setEstadoCabimento("CABIMENTADO");
    manual.setMissaoProcessoId(processo("BILHETE_PASSAGEM"));
    var semCab = linha(3L, "20");
    semCab.setMissaoProcessoId(processo("AJUDA_CUSTO"));
    when(logisticaRepo.findAllByMissaoServId_Uuid(missaoUuid)).thenReturn(List.of(cab, manual, semCab));
    when(gateway.estornar(eq(4495867L), any())).thenReturn(new ResultadoCabimento(true, null));

    service(true).estornarDaMissao(missaoUuid, "x".repeat(150));

    verify(gateway).estornar(4495867L, "x".repeat(100));
    verify(gateway, never()).estornar(eq(777L), any());
    assertThat(cab.getEstadoCabimento()).isEqualTo("ANULADO");
    assertThat(manual.getEstadoCabimento()).isEqualTo("CABIMENTADO");
  }

  @Test
  void estornoRecusadoBloqueiaOCancelamentoSalvoSeJaEstiverAnulado() {
    var missaoUuid = UUID.randomUUID();
    var cab = linha(1L, "1000");
    cab.setCabId(10L);
    cab.setEstadoCabimento("CABIMENTADO");
    cab.setMissaoProcessoId(processo("AJUDA_CUSTO"));
    when(logisticaRepo.findAllByMissaoServId_Uuid(missaoUuid)).thenReturn(List.of(cab));
    when(gateway.estornar(eq(10L), any())).thenReturn(new ResultadoCabimento(false, "reconciliado"));
    when(gateway.consultarEstado(10L)).thenReturn(new EstadoCabimento(10L, "EM_PAGAMENTO", "N", null, null, null, null));

    assertThatThrownBy(() -> service(true).estornarDaMissao(missaoUuid, "motivo"))
        .isInstanceOf(IgrpResponseStatusException.class)
        .hasMessageContaining("reconciliado");
    assertThat(cab.getEstadoCabimento()).isEqualTo("CABIMENTADO");

    when(gateway.consultarEstado(10L)).thenReturn(new EstadoCabimento(10L, "ANULADO", "N", null, null, null, null));
    service(true).estornarDaMissao(missaoUuid, "motivo");
    assertThat(cab.getEstadoCabimento()).isEqualTo("ANULADO");
  }

  @Test
  void cancelarComOServicoDesligadoNaoChamaNada() {
    service(false).estornarDaMissao(UUID.randomUUID(), "motivo");
    verifyNoInteractions(gateway, logisticaRepo);
  }

  private static MissaoProcessoEntity processo(String tipo) {
    var missao = new MissaoServicoEntity();
    missao.setNrMissao(19L);
    missao.setAno(2026);
    var p = new MissaoProcessoEntity();
    p.setId(10L);
    p.setUuid(UUID.randomUUID());
    p.setTipoProcesso(tipo);
    p.setMissaoServId(missao);
    return p;
  }

  private static MissaoLogisticaEntity linha(Long id, String valor) {
    var l = new MissaoLogisticaEntity();
    l.setId(id);
    l.setEstado("A");
    l.setValorTotal(new BigDecimal(valor));
    return l;
  }

  private static MissaoLogisticaDetEntity det(MissaoLogisticaEntity linha, Long nif) {
    var fun = new FuncionarioEntity();
    fun.setNif(nif);
    fun.setNome("Colaborador " + linha.getId());
    var colab = new MissaoColaboradorEntity();
    colab.setId(linha.getId() + 100);
    colab.setFunId(fun);
    var det = new MissaoLogisticaDetEntity();
    det.setEstado("A");
    det.setMissaoLogistId(linha);
    det.setMissaoColabId(colab);
    return det;
  }
}
