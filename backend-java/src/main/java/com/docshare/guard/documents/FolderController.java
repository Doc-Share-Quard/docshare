package com.docshare.guard.documents;

import com.docshare.guard.auth.AuthenticatedUser;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/folders")
public class FolderController {
    private final FolderService folders;

    public FolderController(FolderService folders) {
        this.folders = folders;
    }

    @GetMapping("/root")
    public FolderService.Entry root(Principal principal) {
        return folders.personalRoot(AuthenticatedUser.id(principal));
    }

    @GetMapping("/{folderId}/children")
    public List<FolderService.Entry> contents(Principal principal, @PathVariable UUID folderId) {
        return folders.contents(AuthenticatedUser.id(principal), folderId);
    }

    @PostMapping("/{folderId}/children")
    @ResponseStatus(HttpStatus.CREATED)
    public FolderService.Entry create(Principal principal, @PathVariable UUID folderId, @RequestBody Name input) {
        return folders.createFolder(AuthenticatedUser.id(principal), folderId, input.name());
    }

    @PostMapping(value = "/{folderId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public FolderService.Entry upload(Principal principal, @PathVariable UUID folderId,
            @RequestParam("file") MultipartFile file) {
        return folders.upload(AuthenticatedUser.id(principal), folderId, file);
    }

    @DeleteMapping("/{folderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable UUID folderId) {
        folders.deleteEmpty(AuthenticatedUser.id(principal), folderId);
    }

    public record Name(String name) {}
}
