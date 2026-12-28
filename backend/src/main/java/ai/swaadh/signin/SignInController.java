package ai.swaadh.signin;

import java.time.Duration;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import ai.swaadh.common.Cookies;
import ai.swaadh.common.Problem;
import ai.swaadh.model.Restaurant;
import ai.swaadh.model.RestaurantRepository;
import ai.swaadh.model.Role;
import ai.swaadh.restaurant.RestaurantService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
class SignInController {
    record PinForm(String code, String pin) {}
    record OwnerForm(String email, String password) {}
    record SignedIn(Role role, String restaurant, String code) {}

    private final SignInService signIns;
    private final RestaurantService restaurantService;
    private final RestaurantRepository restaurants;

    SignInController(SignInService signIns, RestaurantService restaurantService, RestaurantRepository restaurants) {
        this.signIns = signIns;
        this.restaurantService = restaurantService;
        this.restaurants = restaurants;
    }

    @GetMapping("/api/{app:kitchen|staff}/sign-in")
    SignedIn who(HttpServletRequest request) {
        SignInService.Who who = signIns.who(Cookies.read(request, SignInCheck.COOKIE))
                .orElseThrow(() -> Problem.signIn("Please sign in."));
        return signedIn(who.role(), who.restaurantId());
    }

    @PostMapping("/api/{app:kitchen|staff}/sign-in")
    SignedIn signIn(@PathVariable String app, @RequestBody PinForm form, HttpServletRequest request,
            HttpServletResponse response) {
        if (form.pin() == null || form.pin().length() > 12 || form.code() == null || form.code().length() > 60) {
            throw Problem.invalid("Enter the restaurant code and PIN.");
        }
        SignInService.App target = app.equals("kitchen") ? SignInService.App.KITCHEN : SignInService.App.STAFF;
        return finish(signIns.signIn(target, form.code(), form.pin(), request.getRemoteAddr()), "/api/" + app, request, response);
    }

    @PostMapping("/api/staff/sign-in/owner")
    SignedIn owner(@RequestBody OwnerForm form, HttpServletRequest request, HttpServletResponse response) {
        if (form.email() == null || form.email().length() > 254 || form.password() == null || form.password().length() > 200) {
            throw Problem.signIn("Wrong email or password.");
        }
        return finish(signIns.signInOwner(form.email(), form.password(), request.getRemoteAddr()), "/api/staff", request, response);
    }

    @PostMapping("/api/staff/sign-up")
    SignedIn signUp(@RequestBody RestaurantService.SignUp form, HttpServletRequest request, HttpServletResponse response) {
        signIns.allowSignUp(request.getRemoteAddr());
        return finish(restaurantService.signUp(form), "/api/staff", request, response);
    }

    @DeleteMapping("/api/{app:kitchen|staff}/sign-in")
    void signOut(@PathVariable String app, HttpServletRequest request, HttpServletResponse response) {
        signIns.signOut(Cookies.read(request, SignInCheck.COOKIE));
        Cookies.write(request, response, SignInCheck.COOKIE, "", "/api/" + app, Duration.ZERO);
    }

    private SignedIn finish(SignInService.Result result, String path, HttpServletRequest request, HttpServletResponse response) {
        Cookies.write(request, response, SignInCheck.COOKIE, result.token(), path, SignInService.STAYS_SIGNED_IN);
        return signedIn(result.role(), result.restaurantId());
    }

    private SignedIn signedIn(Role role, long restaurantId) {
        Restaurant r = restaurants.findById(restaurantId).orElseThrow();
        return new SignedIn(role, r.name, r.code);
    }
}
