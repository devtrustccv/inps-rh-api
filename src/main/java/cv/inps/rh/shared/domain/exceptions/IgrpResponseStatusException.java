package cv.inps.rh.shared.domain.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.util.HashMap;

public class IgrpResponseStatusException extends ErrorResponseException {

  public IgrpResponseStatusException(HttpStatusCode status) {
    super(status);
  }

  public IgrpResponseStatusException(HttpStatusCode status, ProblemDetail body, Throwable cause) {
    super(status, body, cause);
  }

  public static IgrpResponseStatusException of(HttpStatus status) {
    return new IgrpResponseStatusException(status);
  }

  public static IgrpResponseStatusException of(HttpStatus status, String title) {
    var problemDetail = ProblemDetail.forStatus(status);
    problemDetail.setTitle(title);
    return new IgrpResponseStatusException(status, problemDetail, null);
  }

  public static IgrpResponseStatusException of(HttpStatusCode status, String title) {
    HttpStatus httpStatus = HttpStatus.resolve(status.value());
    if (httpStatus == null) {
      httpStatus = HttpStatus.INTERNAL_SERVER_ERROR; // fallback
    }
    return of(httpStatus, title);
  }

  public static <T> IgrpResponseStatusException of(HttpStatus status, String title, T details) {
    var problemDetail = ProblemDetail.forStatus(status);
    problemDetail.setTitle(title);

    // usando HashMap para aceitar null
    var props = new HashMap<String, Object>();
    props.put("details", details);
    problemDetail.setProperties(props);

    return new IgrpResponseStatusException(status, problemDetail, null);
  }

  public static IgrpResponseStatusException notFound(String title) {
    return notFound(title, null);
  }

  public static <T> IgrpResponseStatusException notFound(String title, T details) {
    return of(HttpStatus.NOT_FOUND, title, details);
  }

  public static IgrpResponseStatusException badRequest(String title) {
    return of(HttpStatus.BAD_REQUEST, title);
  }

  public static <T>IgrpResponseStatusException badRequest(String title, T details) {
    return of(HttpStatus.BAD_REQUEST, title, details);
  }

  public static IgrpResponseStatusException serviceUnavailable(String title) {
    return of(HttpStatus.SERVICE_UNAVAILABLE, title);
  }

  public static IgrpResponseStatusException internalServerError(String title) {
    return of(HttpStatus.INTERNAL_SERVER_ERROR, title);
  }

  public static IgrpResponseStatusException conflict(String title) {
    var problemDetail = ProblemDetail.forStatus(HttpStatus.CONFLICT);
    problemDetail.setTitle(title);
    return new IgrpResponseStatusException(HttpStatus.CONFLICT, problemDetail, null);
  }

  public static IgrpResponseStatusException conflictByAnotherTableDependency() {
    return conflict("Não é possível eliminar este registo porque já se encontra associado a outros dados.");
  }

  /** Conflito de eliminação com mensagem própria (ex.: "Não é possível eliminar este tipo de contrato…"). */
  public static IgrpResponseStatusException conflictByAnotherTableDependency(String mensagem) {
    return conflict(mensagem);
  }
}
