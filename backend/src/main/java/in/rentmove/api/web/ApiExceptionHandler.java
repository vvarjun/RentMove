package in.rentmove.api.web;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;

/** Returns a small JSON body for API errors so the Angular client can show a useful message. */
@RestControllerAdvice public class ApiExceptionHandler {
 public record ApiError(Instant timestamp,int status,String error,String detail,String path){}

 @ExceptionHandler(ResponseStatusException.class)
 public ResponseEntity<ApiError> status(ResponseStatusException ex,HttpServletRequest request){
  HttpStatus status=HttpStatus.resolve(ex.getStatusCode().value());
  if(status==null)status=HttpStatus.BAD_REQUEST;
  String detail=ex.getReason()==null?status.getReasonPhrase():ex.getReason();
  ResponseEntity<ApiError> r=body(status,detail,request);
  // Keep headers such as Retry-After (rate limits) that the exception carries.
  return ex.getHeaders().isEmpty()?r:ResponseEntity.status(r.getStatusCode()).headers(ex.getHeaders()).body(r.getBody());
 }

 @ExceptionHandler(MethodArgumentNotValidException.class)
 public ResponseEntity<ApiError> validation(MethodArgumentNotValidException ex,HttpServletRequest request){
  String detail=ex.getBindingResult().getFieldErrors().stream().findFirst()
    .map(f->f.getField()+": "+f.getDefaultMessage()).orElse("Invalid request");
  return body(HttpStatus.BAD_REQUEST,detail,request);
 }

 /** Database errors: a hidden listing becomes a clear 409; anything else is logged and returned as a generic 500. */
 @ExceptionHandler(org.springframework.dao.DataAccessException.class)
 public ResponseEntity<ApiError> database(org.springframework.dao.DataAccessException ex,HttpServletRequest request){
  if(FlaggedListingError.matches(ex))return body(HttpStatus.CONFLICT,FlaggedListingError.MESSAGE,request);
  org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class).error("Database error on {}",request.getRequestURI(),ex);
  return body(HttpStatus.INTERNAL_SERVER_ERROR,"The request could not be completed",request);
 }

 @ExceptionHandler(HttpMessageNotReadableException.class)
 public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex,HttpServletRequest request){
  return body(HttpStatus.BAD_REQUEST,"Malformed request body",request);
 }

 private ResponseEntity<ApiError> body(HttpStatus status,String detail,HttpServletRequest request){
  return ResponseEntity.status(status).body(new ApiError(Instant.now(),status.value(),status.getReasonPhrase(),detail,request.getRequestURI()));
 }
}
