package cv.inps.rh.funcionario.infrastructure.mappers;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.dto.CarreiraNovoDTO;
import cv.inps.rh.funcionario.application.dto.DadosContratuaisReqDTO;
import cv.inps.rh.funcionario.application.dto.DadosContratuaisRespDTO;
import cv.inps.rh.funcionario.application.dto.EncargosDescontosRespDTO;
import cv.inps.rh.funcionario.application.dto.SubsidioRespDTO;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.util.ValidationUtil;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.util.List;

@Component
@RequiredArgsConstructor
public class DadosContratuaisMapper {

  @PersistenceContext
  private EntityManager em;


  public TiposRelacionamentoEntity toRelacionamento(DadosContratuaisReqDTO dc, Estado estado) {
    if (dc == null) return null;
    var tr = new TiposRelacionamentoEntity();
    tr.setCargoId(ValidationUtil.ref(em, ParamCargoEntity.class, dc.getCargoPosicaoId()));
    tr.setSalario(dc.getSalario());
    tr.setMoeda(dc.getMoeda());
    tr.setTipoSituacao(dc.getTipoCarreira() != null ? dc.getTipoCarreira() : "NOVO_CONTRATO");
    tr.setFlgProcessa(dc.getFlgProcessa() != null ? dc.getFlgProcessa() : 1);
    tr.setObs("NOVO_CONTRATO");
    tr.setDataInicio(dc.getDataInicio());
    tr.setDataFim(dc.getDataFim());
    tr.setReferente("REGISTO_COLABORADOR");
    tr.setUuid(UuidCreator.getTimeOrderedEpoch());
    tr.setEstado(estado);
    return tr;
  }

  /**
   * Overload do ecrã de CARREIRA (CarreiraNovoDTO). Mesmo mapeamento base do {@code toRelacionamento}
   * acima — o {@code novaCarreira} sobrepõe depois as dimensões partilhadas a partir do vínculo atual.
   */
  public TiposRelacionamentoEntity toRelacionamento(CarreiraNovoDTO dc, Estado estado) {
    if (dc == null) return null;
    var tr = new TiposRelacionamentoEntity();
    tr.setCargoId(ValidationUtil.ref(em, ParamCargoEntity.class, dc.getCargoPosicaoId()));
    tr.setSalario(dc.getSalario());
    tr.setMoeda(dc.getMoeda());
    tr.setTipoSituacao(dc.getTipoCarreira() != null ? dc.getTipoCarreira() : "NOVO_CONTRATO");
    tr.setFlgProcessa(dc.getFlgProcessa() != null ? dc.getFlgProcessa() : 1);
    tr.setObs("NOVO_CONTRATO");
    tr.setDataInicio(dc.getDataInicio());
    tr.setDataFim(dc.getDataFim());
    tr.setReferente("REGISTO_COLABORADOR");
    tr.setUuid(UuidCreator.getTimeOrderedEpoch());
    tr.setEstado(estado);
    return tr;
  }

  public void toUpdateRelacionamento(TiposRelacionamentoEntity tr, DadosContratuaisReqDTO dc) {
    if (dc == null) return ;
    tr.setCargoId(ValidationUtil.ref(em, ParamCargoEntity.class, dc.getCargoPosicaoId()));
    tr.setSalario(dc.getSalario());
    tr.setMoeda(dc.getMoeda());
    tr.setTipoSituacao("NOVO_CONTRATO");
    tr.setObs("NOVO_CONTRATO");
    tr.setDataInicio(dc.getDataInicio());
    tr.setDataFim(dc.getDataFim());
    tr.setReferente("REGISTO_COLABORADOR");

  }


  public ValidacaoEntity toValidacaoInsert(String TipoAccao, String referenciaName, Estado estado) {
    var v = new ValidacaoEntity();
    v.setTipoAccao(TipoAccao);
    v.setReferenciaName(referenciaName);
    v.setEstado(estado);
    v.setUuid(UuidCreator.getTimeOrderedEpoch());
    return v;
  }

  public SituacaoLaboralEntity toSituacaoLaboral(DadosContratuaisReqDTO dc, ParamSituacaoEntity param, Estado estado,
                                                 String motivoSituacaoLaboral, String observacao) {
    var sl = new SituacaoLaboralEntity();
    sl.setSituacaoLaboralId(param);
    sl.setTipoSituacao(motivoSituacaoLaboral);
    sl.setDataInicio(dc.getDataInicio());
    sl.setDataFim(dc.getDataFim());
    sl.setEstado(estado);
    sl.setObs(observacao);
    sl.setUuid(UuidCreator.getTimeOrderedEpoch());
    return sl;
  }

  public void toUpdateSituacaoLaboral(SituacaoLaboralEntity entity, DadosContratuaisReqDTO dc) {
    if (dc == null) return;
    entity.setDataInicio(dc.getDataInicio());
    entity.setDataFim(dc.getDataFim());
    entity.setSituacaoLaboralId(ValidationUtil.ref(em, ParamSituacaoEntity.class, dc.getSituacaoLaboralId()));

  }


  public DadosContratuaisRespDTO dadosContratuaisRespDTO
      (TiposRelacionamentoEntity tiposRelacionamento,
       List<DefPagamentoEntity> pagamentosDescontos,List<DefinicaoRemuneracaoEntity> remuneracoes ) {
    if (tiposRelacionamento == null) return null;

    DadosContratuaisRespDTO dcr = new DadosContratuaisRespDTO();

    dcr.setTipoContratoId(tiposRelacionamento.getContrVinculoId() != null ? tiposRelacionamento.getContrVinculoId().getTpContratoId().getId() : null);
    dcr.setTipoContratoDesc(tiposRelacionamento.getContrVinculoId() != null ? tiposRelacionamento.getContrVinculoId().getTpContratoId().getNome() : null);

    dcr.setSituacaoLaboralId(tiposRelacionamento.getSituacLaboralId() != null ? tiposRelacionamento.getSituacLaboralId().getSituacaoLaboralId().getId() : null);


    dcr.setCargoPosicaoId(tiposRelacionamento.getCargoId() != null ? tiposRelacionamento.getCargoId().getId() : null);
    dcr.setCargoPosicaoDesc(tiposRelacionamento.getCargoId() != null ? tiposRelacionamento.getCargoId().getNome() : null);


    if(tiposRelacionamento.getMobId()!=null){
      if(tiposRelacionamento.getMobId().getInstidId() != null) {
        dcr.setDirecaoId(tiposRelacionamento.getMobId().getInstidId().getId());
        dcr.setDirecaoDesc(tiposRelacionamento.getMobId().getInstidId().getNome());
      }
      if(tiposRelacionamento.getMobId().getSecaoId() != null) {
        dcr.setSeccaoId(tiposRelacionamento.getMobId().getSecaoId().getId());
        dcr.setSeccaoDesc(tiposRelacionamento.getMobId().getSecaoId().getNome());
      }
    }

    // Carreira sem CARR_PCCS_ID (dados antigos) não pode impedir o formulário de abrir.
    var carrPccs = tiposRelacionamento.getCarreiraId() != null ? tiposRelacionamento.getCarreiraId().getCarrPccsId() : null;
    dcr.setCarreiraId(carrPccs != null ? carrPccs.getId() : null);
    dcr.setCarreiraDesc(carrPccs != null ? carrPccs.getNome() : null);

    dcr.setCategoriaId(tiposRelacionamento.getCarreiraId()!=null ?
        tiposRelacionamento.getCarreiraId().getCategoriaId() != null ?
            tiposRelacionamento.getCarreiraId().getCategoriaId().getId() : null : null);

    dcr.setCategoriaDesc(tiposRelacionamento.getCarreiraId()!=null ?
        tiposRelacionamento.getCarreiraId().getCategoriaId()!=null ?
            tiposRelacionamento.getCarreiraId().getCategoriaId().getNome() : null : null);

    // Escalão: com carreira vem do escalão da carreira; PCCS SEM carreira grava o escalão
    // directamente no tiprel (RH_T_TIPOS_RELACIONAMENTO.ESCALAO_ID) — usar esse como fallback
    // para o round-trip get-by-id -> validar funcionar (senão volta null e a validação rejeita).
    var escRef = tiposRelacionamento.getCarreiraId() != null
        ? tiposRelacionamento.getCarreiraId().getEscalaoId()
        : tiposRelacionamento.getEscalaoId();

    // Vínculo sem carreira + PCCS: não há RH_T_CARREIRA, mas o ecrã mostra Carreira e só lista os
    // escalões da carreira escolhida. Devolve a carreira do próprio escalão (ParamEscalao.paramCarrId),
    // só para exibição — sem isto o Escalão gravado aparecia vazio ao abrir o registo.
    if (tiposRelacionamento.getCarreiraId() == null && escRef != null && escRef.getParamCarrId() != null) {
      dcr.setCarreiraId(escRef.getParamCarrId().getId());
      dcr.setCarreiraDesc(escRef.getParamCarrId().getNome());
    }

    dcr.setEscalaoReferenciaId(escRef != null ? escRef.getId() : null);

    dcr.setEscalaoReferenciaDesc(escRef != null ? escRef.getEscalao() : null);

    if(tiposRelacionamento.getMobId()!=null){
      if(tiposRelacionamento.getMobId().getLocalTrabId() != null) {
        dcr.setLocalTrabalhoId(tiposRelacionamento.getMobId().getLocalTrabId().getId());
        dcr.setLocalTrabalhoDesc(tiposRelacionamento.getMobId().getLocalTrabId().getNome());
      }
    }

    dcr.setTipoVinculoLaboralId(tiposRelacionamento.getContrVinculoId() != null ? tiposRelacionamento.getContrVinculoId().getVinculoId().getId() : null);
    dcr.setTipoVinculoLaboralDesc(tiposRelacionamento.getContrVinculoId() != null ? tiposRelacionamento.getContrVinculoId().getVinculoId().getNome() : null);

    dcr.setSalario(tiposRelacionamento.getSalario());
    dcr.setMoeda(tiposRelacionamento.getMoeda());
    dcr.setDataInicio(tiposRelacionamento.getDataInicio());
    dcr.setDataFim(tiposRelacionamento.getDataFim());
    dcr.setRegimeTrabalho(tiposRelacionamento.getRegimeId()!=null ? tiposRelacionamento.getRegimeId().getTipoRegime() : null);

    if (tiposRelacionamento.getContrVinculoId() != null)
      dcr.setDuracaoMeses(tiposRelacionamento.getContrVinculoId().getDuracao());

    // Subsídios
   if (!CollectionUtils.isEmpty(remuneracoes)) {
      var subs = remuneracoes.stream().map(s -> {
        SubsidioRespDTO sr = new SubsidioRespDTO();
        sr.setId(s.getId());
        sr.setTipoSubsidioId(s.getTmId() != null ? s.getTmId().getId() : null);
        sr.setTipoSubsidioDesc(s.getTmId() != null ? s.getTmId().getDescricao() : null);
        sr.setPercentagem(s.getPercentagem() != null ? s.getPercentagem() : BigDecimal.ZERO);
        // Subsídio por percentagem: o valor está nulo na BD e assim vai (o front calcula-o só para a
        // remuneração); sem percentagem mantém-se 0 quando vazio.
        boolean porPercentagem = s.getPercentagem() != null && s.getPercentagem().signum() > 0;
        sr.setValor(s.getValor() != null ? s.getValor() : (porPercentagem ? null : BigDecimal.ZERO));
        sr.setObservacoes(s.getObs());
        sr.setEstado(s.getEstado() != null ? s.getEstado().getCode() : null);
        sr.setEstadoDesc(s.getEstado() != null ? s.getEstado().getDescription() : null);
        sr.setBloqueado(cv.inps.rh.funcionario.application.rules.MovimentoBloqueioRules.soDataFimEObs(s));
        return sr;
      }).toList();

      dcr.setSubsidios(subs);
    }

    // Encargos / descontos
    if (!CollectionUtils.isEmpty(pagamentosDescontos)) {
      var encs = pagamentosDescontos.stream().map(e -> {
        EncargosDescontosRespDTO er = new EncargosDescontosRespDTO();
        er.setId(e.getId());
        er.setTipoEncargoId(e.getTmId() != null ? e.getTmId().getId() : null);
        er.setTipoEncargoDesc(e.getTmId() != null ? e.getTmId().getDescricao() : null);
        er.setValor(e.getValor() != null ? e.getValor() : BigDecimal.ZERO);
        er.setPercentagem(e.getPercentagem() != null ? e.getPercentagem() : BigDecimal.ZERO);
        er.setDataInicio(e.getDataInicio());
        er.setDataFim(e.getDataFim());
        er.setObservacoes(e.getObs());
        er.setEstado(e.getEstado() != null ? e.getEstado().getCode() : null);
        er.setEstadoDesc(e.getEstado() != null ? e.getEstado().getDescription() : null);
        er.setBloqueado(cv.inps.rh.funcionario.application.rules.MovimentoBloqueioRules.soDataFimEObs(e));
        return er;
      }).toList();

      dcr.setEncargosDescontos(encs);
    }

    dcr.setEstado(tiposRelacionamento.getEstado() != null ? tiposRelacionamento.getEstado().getCode() : null);
    dcr.setEstadoDesc(tiposRelacionamento.getEstado() != null ? tiposRelacionamento.getEstado().getDescription() : null);

    return dcr;
  }


  public TiposRelacionamentoEntity clone(TiposRelacionamentoEntity original) {

    TiposRelacionamentoEntity clone = new TiposRelacionamentoEntity();
    clone.setUuid(IdentificadorUnico.create().valor());
    clone.setCargoId(original.getCargoId());
    clone.setEscalaoId(original.getEscalaoId());
    clone.setSalario(original.getSalario());
    clone.setMoeda(original.getMoeda());
    clone.setTipoSituacao(original.getTipoSituacao());
    clone.setCarreiraId(original.getCarreiraId());
    clone.setMobId(original.getMobId());
    clone.setRegimeId(original.getRegimeId());
    clone.setTiprelId(original); // se quiser referenciar o anterior
    clone.setContrVinculoId(original.getContrVinculoId());
    clone.setEstado(original.getEstado());
    clone.setDataInicio(original.getDataInicio());
    clone.setEstActAdm(original.getEstActAdm());
    clone.setFunId(original.getFunId());
    clone.setObs(original.getObs());
    clone.setSituacLaboralId(original.getSituacLaboralId());
    clone.setReferente(original.getReferente());
    clone.setUltProc(original.getUltProc());
    clone.setMotivoSitLab(original.getMotivoSitLab());
    // O clone é sempre um INSERT novo: FLG_PROCESSA nasce com 1 (regra da analista), não herda o
    // valor do anterior (um anterior a 0 passava 0 ao novo). Quem precisa de outro valor sobrepõe depois.
    clone.setFlgProcessa(1);

    return clone;
  }


}
