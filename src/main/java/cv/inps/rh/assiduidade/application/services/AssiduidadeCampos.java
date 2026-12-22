package cv.inps.rh.assiduidade.application.services;

import cv.inps.rh.shared.application.detalhe.Campos;
import cv.inps.rh.shared.infrastructure.persistence.entity.AbonosBeneficiosEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.AbonosBeneficiosEntity_;
import cv.inps.rh.shared.infrastructure.persistence.entity.DispensaEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.DispensaEntity_;
import cv.inps.rh.shared.infrastructure.persistence.entity.FeriasGozadasEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.FeriasGozadasEntity_;
import cv.inps.rh.shared.infrastructure.persistence.entity.PedidoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.PedidoEntity_;
import org.springframework.data.util.Lazy;
import org.springframework.stereotype.Component;

/**
 * Campos da grelha "Detalhe de alterações" para os pedidos de eliminação da assiduidade (o registo
 * tal como está, congelado na validação DELETE). Mesmo padrão de {@code DossierCampos}: Lazy
 * obrigatório, porque os atributos do metamodel só ficam preenchidos depois do arranque do JPA.
 */
@Component
public class AssiduidadeCampos {

  public static final String T_DISPENSA = "RH_T_DISPENSA";
  public static final String T_FERIAS_GOZADAS = "RH_T_FERIAS_GOZADAS";
  public static final String T_PEDIDO = "RH_T_PEDIDO";
  public static final String T_ABONOS_BENEFICIOS = "RH_T_ABONOS_BENEFICIOS";

  private final Lazy<Campos<DispensaEntity>> dispensa = Lazy.of(() ->
      Campos.de(DispensaEntity.class)
          .campo(DispensaEntity_.tipoDispensa, "Tipo de dispensa")
          .campo(DispensaEntity_.descricaoMotivo, "Motivo")
          .data(DispensaEntity_.dataInicio, "Data início")
          .data(DispensaEntity_.dataFim, "Data fim")
          .campo(DispensaEntity_.horaInicio, "Hora início")
          .campo(DispensaEntity_.horaFim, "Hora fim"));

  private final Lazy<Campos<FeriasGozadasEntity>> ferias = Lazy.of(() ->
      Campos.de(FeriasGozadasEntity.class)
          .data(FeriasGozadasEntity_.dataInicio, "Data início")
          .data(FeriasGozadasEntity_.dataFim, "Data fim")
          .campo(FeriasGozadasEntity_.numDia, "Número de dias"));

  private final Lazy<Campos<PedidoEntity>> pedido = Lazy.of(() ->
      Campos.de(PedidoEntity.class)
          .campo(PedidoEntity_.tipoPedido, "Tipo de pedido")
          .campo(PedidoEntity_.origem, "Origem")
          .campo(PedidoEntity_.etapa, "Etapa"));

  private final Lazy<Campos<AbonosBeneficiosEntity>> licenca = Lazy.of(() ->
      Campos.de(AbonosBeneficiosEntity.class)
          .data(AbonosBeneficiosEntity_.dataInicio, "Data início")
          .data(AbonosBeneficiosEntity_.dataFim, "Data fim")
          .campo(AbonosBeneficiosEntity_.obs, "Observações"));

  public Campos<DispensaEntity> dispensa() {
    return dispensa.get();
  }

  public Campos<FeriasGozadasEntity> ferias() {
    return ferias.get();
  }

  public Campos<PedidoEntity> pedido() {
    return pedido.get();
  }

  public Campos<AbonosBeneficiosEntity> licenca() {
    return licenca.get();
  }
}
