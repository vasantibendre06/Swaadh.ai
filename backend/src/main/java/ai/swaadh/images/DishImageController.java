package ai.swaadh.images;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ai.swaadh.common.Problem;

/** Anyone can see a dish photo, like the menu. Only the owner can change one (everything under /api/staff/owner). */
@RestController
class DishImageController {
    record Saved(long imageVersion) {}

    private final DishImages images;

    DishImageController(DishImages images) {
        this.images = images;
    }

    /** The URL carries the photo's version, so a phone can keep it for a long time. */
    @GetMapping("/api/dishes/{id}/image")
    ResponseEntity<byte[]> image(@PathVariable long id) {
        DishImages.Image image = images.get(id).orElseThrow(() -> Problem.notFound("This dish has no photo."));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(image.bytes());
    }

    /** The body is the photo itself. */
    @PutMapping(path = "/api/staff/owner/dishes/{id}/image", consumes = {"image/jpeg", "image/png", "image/webp"})
    Saved upload(@PathVariable long id, @RequestBody byte[] photo,
            @RequestParam(required = false) String credit) {
        return new Saved(images.put(id, photo, credit));
    }

    @DeleteMapping("/api/staff/owner/dishes/{id}/image")
    void remove(@PathVariable long id) {
        images.remove(id);
    }
}
