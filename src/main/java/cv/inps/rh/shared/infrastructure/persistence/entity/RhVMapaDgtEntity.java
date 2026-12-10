package cv.inps.rh.shared.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Vista RH_V_MAPA_DGT — uma linha por colaborador para o Mapa DGT (Lista Férias → Exportar Mapa DGT).
 *
 * <p>A vista não tem coluna de identificação; enquanto não tiver (pedido: FUN_ID), a chave é
 * NUM_BENEFICIARIO_PS + DATA_INICIO. Atenção: o Hibernate descarta linhas com a chave a null.
 */
@Getter
@Entity
@Immutable
@Table(name = "RH_V_MAPA_DGT")
@IdClass(RhVMapaDgtEntity.Chave.class)
public class RhVMapaDgtEntity {

  @Id
  @Column(name = "NUM_BENEFICIARIO_PS")
  private String numBeneficiarioPs;

  @Id
  @Column(name = "DATA_INICIO")
  private LocalDate dataInicio;

  @Column(name = "NOME")
  private String nome;

  @Column(name = "CATEGORIA_PROFISSIONAL")
  private String categoriaProfissional;

  @Column(name = "PROFISSAO")
  private String profissao;

  @Column(name = "SITUACAO_PROFISSAO")
  private String situacaoProfissao;

  @Column(name = "HABILITACAO")
  private String habilitacao;

  @Column(name = "LINHA")
  private Long linha;

  @Column(name = "SEXO")
  private String sexo;

  @Column(name = "DATA_NASCIMENTO")
  private LocalDate dataNascimento;

  @Column(name = "DATA_ADMISSAO_EMPRESA")
  private LocalDate dataAdmissaoEmpresa;

  @Column(name = "DATA_ULTIMA_PROMOCAO")
  private LocalDate dataUltimaPromocao;

  @Column(name = "BASE")
  private BigDecimal base;

  @Column(name = "PRESTACOES_REGULARES")
  private BigDecimal prestacoesRegulares;

  @Column(name = "PRESTACOES_IRREGULARES")
  private BigDecimal prestacoesIrregulares;

  @Column(name = "HORAS_EXTRAORDINARIAS")
  private BigDecimal horasExtraordinarias;

  @Column(name = "MENSAIS")
  private BigDecimal mensais;

  @Column(name = "EXTRAORDINARIAS")
  private BigDecimal extraordinarias;

  @Column(name = "PER_NORMAL_TRAB_SEMANA")
  private BigDecimal perNormalTrabSemana;

  @Column(name = "DATA_FIM")
  private LocalDate dataFim;

  // Na vista estão como NUMBER (deviam ser DATE). Com ddl-auto=validate o tipo Java tem de seguir a
  // vista: quando passarem a DATE, trocar para LocalDate aqui e para Tipo.DATA no Excel.
  @Column(name = "FERIAS_DATA_INICIO")
  private BigDecimal feriasDataInicio;

  @Column(name = "FERIAS_DATA_FIM")
  private BigDecimal feriasDataFim;

  @Column(name = "ILHA_ID")
  private Long ilhaId;

  @Column(name = "ILHA")
  private String ilha;

  @NoArgsConstructor
  @EqualsAndHashCode
  public static class Chave implements Serializable {
    private String numBeneficiarioPs;
    private LocalDate dataInicio;
  }
}
