package ai.swaadh.common;

import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ProblemHandler {
    record Body(String code, String message) {}

    @ExceptionHandler
    ResponseEntity<Body> expected(Problem problem, jakarta.servlet.http.HttpServletRequest request) {
        // A live-updates stream can't carry a JSON body; the status alone tells the screen what happened.
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/event-stream")) {
            return ResponseEntity.status(problem.status).build();
        }
        return ResponseEntity.status(problem.status).body(new Body(problem.code, problem.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<Body> invalid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(field -> field.getField() + " " + field.getDefaultMessage()).collect(Collectors.joining(", "));
        return ResponseEntity.badRequest().body(new Body("invalid", message));
    }

    @ExceptionHandler
    ResponseEntity<Body> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(new Body("invalid", "That request could not be read."));
    }
}
