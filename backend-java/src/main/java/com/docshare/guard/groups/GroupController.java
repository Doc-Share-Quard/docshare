package com.docshare.guard.groups;

import com.docshare.guard.auth.AuthenticatedUser;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/groups")
public class GroupController {
    private final GroupService groups;

    public GroupController(GroupService groups) {
        this.groups = groups;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public GroupService.Group create(Principal principal, @RequestBody Name input) {
        return groups.create(AuthenticatedUser.id(principal), input.name());
    }

    @PatchMapping("/{groupId}")
    public GroupService.Group rename(Principal principal, @PathVariable UUID groupId, @RequestBody Name input) {
        return groups.rename(AuthenticatedUser.id(principal), groupId, input.name());
    }

    @PutMapping("/{groupId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addMember(Principal principal, @PathVariable UUID groupId, @PathVariable UUID memberId) {
        groups.addMember(AuthenticatedUser.id(principal), groupId, memberId);
    }

    @DeleteMapping("/{groupId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(Principal principal, @PathVariable UUID groupId, @PathVariable UUID memberId) {
        groups.removeMember(AuthenticatedUser.id(principal), groupId, memberId);
    }

    public record Name(String name) {}
}
