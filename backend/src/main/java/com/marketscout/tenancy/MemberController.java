package com.marketscout.tenancy;

import com.marketscout.common.audit.ClientIpResolver;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.tenancy.dto.CreateMemberRequest;
import com.marketscout.tenancy.dto.CreateMemberResponse;
import com.marketscout.tenancy.dto.MemberResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/members")
public class MemberController {

    private final MemberService memberService;
    private final ClientIpResolver clientIpResolver;

    public MemberController(MemberService memberService, ClientIpResolver clientIpResolver) {
        this.memberService = memberService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<MemberResponse>> getMembers(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(memberService.listMembers(user));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CreateMemberResponse> createMember(@AuthenticationPrincipal AuthenticatedUser user,
                                                             @RequestBody CreateMemberRequest request,
                                                             HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        CreateMemberResponse response = memberService.createMember(user, request, ip);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteMember(@AuthenticationPrincipal AuthenticatedUser user,
                                             @PathVariable("id") UUID id,
                                             HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        memberService.deleteMember(user, id, ip);
        return ResponseEntity.noContent().build();
    }
}
