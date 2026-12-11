package cv.inps.rh.processamento.domain.service.processamentosalarial;

import cv.inps.rh.processamento.application.dto.EstadoCabimentoDTO;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.CabimentoApi;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.ProcessarSalarioApi;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.model.ResultadoCabimento;
import cv.inps.rh.shared.application.services.IAMUserProfileService;
import cv.inps.rh.shared.config.ApplicationAuditorAware;
import cv.inps.rh.shared.domain.events.EventPublisher;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.IAMUserProfileEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ProcessamentoSalarialEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.ProcessamentoSalarialEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TiposRelacionamentoEntityRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ProcessamentoSalarialWriteServiceCabimentoTest {

  private static final String CABIMENTADO = "CABIMENTADO";
  private static final String AUTORIZADO = "AUTORIZADO";
  private static final String VALIDADO_DEFINITIVO = "VALIDADO_DEFINITIVO";
  private static final String USERNAME = "sub-1";
  private static final String MOTIVO = "Cancelado";
  private static final ResultadoCabimento OK = new ResultadoCabimento(true, null);
  private static final ResultadoCabimento RECUSADO = new ResultadoCabimento(false, "recusado");

  private final ProcessamentoSalarialEntityRepository repository = mock(ProcessamentoSalarialEntityRepository.class);
  private final ApplicationAuditorAware auditorAware = mock(ApplicationAuditorAware.class);
  private final IAMUserProfileService perfis = mock(IAMUserProfileService.class);
  private final ProcessarSalarioApi processarSalarioApi = mock(ProcessarSalarioApi.class);
  private final CabimentoApi cabimentoApi = mock(CabimentoApi.class);

  private ProcessamentoSalarialWriteService service;

  private static ProcessamentoSalarialEntity processo(Long id, Long cabimentoId) {
    var processo = new ProcessamentoSalarialEntity();
    processo.setId(id);
    processo.setCab1Id(cabimentoId);
    return processo;
  }

  @BeforeEach
  void setUp() {
    when(auditorAware.getCurrentSubjectName()).thenReturn(USERNAME);
    when(processarSalarioApi.isEnableCabimentation()).thenReturn(true);
    service = new ProcessamentoSalarialWriteService(
        mock(TiposRelacionamentoEntityRepository.class),
        repository,
        mock(DataSource.class),
        mock(JdbcTemplate.class),
        auditorAware,
        perfis,
        processarSalarioApi,
        cabimentoApi,
        mock(EventPublisher.class),
        new TransactionTemplate(mock(PlatformTransactionManager.class))
    );
  }

  @Test
  void estornaELimpaONumeroDoCabimento() {
    givenCabimentados(processo(1L, 10L));
    when(cabimentoApi.estornar(10L, MOTIVO)).thenReturn(OK);

    service.eliminarCabimento(List.of(1L), MOTIVO);

    verifyEstado(1L, VALIDADO_DEFINITIVO, null, 1);
    verify(repository).limparCabimento(1L);
  }

  @Test
  void naoEliminaOCabimentoQuandoOEstornoERecusado() {
    givenCabimentados(processo(1L, 10L));
    when(cabimentoApi.estornar(10L, MOTIVO)).thenReturn(RECUSADO);
    givenEstado(10L, "PAGO");

    assertThatThrownBy(() -> service.eliminarCabimento(List.of(1L), MOTIVO))
        .isInstanceOf(IgrpResponseStatusException.class);

    verifyEstado(1L, VALIDADO_DEFINITIVO, null, 0);
    verify(repository, never()).limparCabimento(any());
  }

  @Test
  void registaAEliminacaoDeUmCabimentoJaAnuladoNoServicoFinanceiro() {
    givenCabimentados(processo(1L, 10L));
    when(cabimentoApi.estornar(10L, MOTIVO)).thenReturn(RECUSADO);
    givenEstado(10L, "ANULADO");

    service.eliminarCabimento(List.of(1L), MOTIVO);

    verify(repository).limparCabimento(1L);
  }

  @Test
  void exigeMotivoAte100Caracteres() {
    givenCabimentados(processo(1L, 10L));

    assertThatThrownBy(() -> service.eliminarCabimento(List.of(1L), " "))
        .isInstanceOf(IgrpResponseStatusException.class);
    assertThatThrownBy(() -> service.eliminarCabimento(List.of(1L), "x".repeat(101)))
        .isInstanceOf(IgrpResponseStatusException.class);

    verifyNoInteractions(cabimentoApi);
  }

  @Test
  void autorizaComOIdDoSigofEMantemOsJaAutorizadosQuandoOSeguinteERecusado() {
    givenCabimentados(processo(1L, 10L), processo(2L, 20L));
    givenUtilizadorSigof("100176");
    when(cabimentoApi.autorizar(10L, "100176")).thenReturn(OK);
    when(cabimentoApi.autorizar(20L, "100176")).thenReturn(RECUSADO);
    givenEstado(20L, CABIMENTADO);

    assertThatThrownBy(() -> service.autorizar(List.of(1L, 2L)))
        .isInstanceOf(IgrpResponseStatusException.class);

    verifyEstado(1L, AUTORIZADO, USERNAME, 1);
    verifyEstado(2L, AUTORIZADO, USERNAME, 0);
  }

  @Test
  void naoAutorizaSemIdDoSigof() {
    givenCabimentados(processo(1L, 10L));
    givenUtilizadorSigof(null);

    assertThatThrownBy(() -> service.autorizar(List.of(1L)))
        .isInstanceOf(IgrpResponseStatusException.class);

    verifyNoInteractions(cabimentoApi);
  }

  @Test
  void naoAvancaSemNumeroDeCabimento() {
    givenCabimentados(processo(1L, null));

    assertThatThrownBy(() -> service.eliminarCabimento(List.of(1L), MOTIVO))
        .isInstanceOf(IgrpResponseStatusException.class);

    verifyNoInteractions(cabimentoApi);
  }

  @Test
  void mudaSoOEstadoLocalComAIntegracaoDesligada() {
    when(processarSalarioApi.isEnableCabimentation()).thenReturn(false);
    givenCabimentados(processo(1L, null));

    service.autorizar(List.of(1L));

    verifyEstado(1L, AUTORIZADO, USERNAME, 1);
    verifyNoInteractions(cabimentoApi);
  }

  private void givenCabimentados(ProcessamentoSalarialEntity... processos) {
    when(repository.findByIdInAndEstado(any(), eq(CABIMENTADO))).thenReturn(List.of(processos));
  }

  private void givenEstado(Long cabimentoId, String estado) {
    when(cabimentoApi.consultarEstado(cabimentoId))
        .thenReturn(new EstadoCabimentoDTO(cabimentoId, estado, "N", null, null, null, null));
  }

  private void givenUtilizadorSigof(String id) {
    var perfil = new IAMUserProfileEntity();
    perfil.setUserIdOld(id);
    when(perfis.resolverPerfil(USERNAME)).thenReturn(Optional.of(perfil));
  }

  private void verifyEstado(Long id, String estado, String autorizador, int vezes) {
    verify(repository, times(vezes)).atualizarEstadoEUtilizadores(
        List.of(id), List.of(CABIMENTADO), estado, null, null, null, autorizador);
  }
}
