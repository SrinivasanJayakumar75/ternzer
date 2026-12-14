package dev.dp.platform.storage;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/storage")
public class StorageController {

    private final StorageService storage;

    public StorageController(StorageService storage) {
        this.storage = storage;
    }

    @GetMapping
    public List<StorageRepo.StorageView> list() {
        return storage.list();
    }

    @PostMapping
    public StorageRepo.StorageView create(@RequestBody StorageService.CreateStorage body) {
        return storage.create(body);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        storage.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/link/{serviceId}")
    public ResponseEntity<Void> link(@PathVariable UUID id, @PathVariable UUID serviceId) {
        storage.link(id, serviceId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/link/{serviceId}")
    public ResponseEntity<Void> unlink(@PathVariable UUID id, @PathVariable UUID serviceId) {
        storage.unlink(id, serviceId);
        return ResponseEntity.noContent().build();
    }
}
