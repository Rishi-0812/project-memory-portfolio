package com.projectmemory.projects;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {
    @Mock ProjectRepository repository;
    @Mock ProjectScope scope;
    @Mock RecentAuthentication recentAuthentication;
    @InjectMocks ProjectService service;

    @Test
    void creationWritesProjectAndFirstOwnerBeforeReturningIt() {
        UUID actor = UUID.randomUUID();
        when(repository.addMember(any(), eq(actor), eq(ProjectRole.OWNER))).thenReturn(true);
        when(repository.find(any())).thenAnswer(call -> Optional.of(new ProjectView(
                call.getArgument(0), "Atlas", "Description", ProjectRole.OWNER, Instant.now(), Instant.now())));
        ProjectView created = service.create(actor, new ProjectInput(" Atlas ", " Description "));
        verify(scope).activate(actor, created.id());
        verify(repository).insert(created.id(), "Atlas", "Description", actor);
        verify(repository).addMember(created.id(), actor, ProjectRole.OWNER);
        verify(repository).audit(actor, created.id(), "PROJECT_CREATED", created.id(), "SUCCESS");
        assertThat(created.role()).isEqualTo(ProjectRole.OWNER);
    }

    @Test
    void memberCannotUpdateProjectEvenWhenFrontendWouldShowAButton() {
        UUID actor = UUID.randomUUID(); UUID project = UUID.randomUUID();
        when(repository.role(project, actor)).thenReturn(Optional.of(ProjectRole.MEMBER));
        assertThatThrownBy(() -> service.update(actor, project, new ProjectInput("New", "")))
                .isInstanceOfSatisfying(ProjectProblem.class,
                        problem -> assertThat(problem.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(repository, never()).update(any(), any(), any());
    }

    @Test
    void lastOwnerCannotBeRemoved() {
        UUID actor = UUID.randomUUID(); UUID project = UUID.randomUUID();
        when(repository.role(project, actor)).thenReturn(Optional.of(ProjectRole.OWNER));
        when(repository.lockProject(project)).thenReturn(true);
        when(repository.memberRole(project, actor)).thenReturn(Optional.of(ProjectRole.OWNER));
        when(repository.owners(project)).thenReturn(1);
        assertThatThrownBy(() -> service.removeMember(actor, project, actor))
                .isInstanceOfSatisfying(ProjectProblem.class,
                        problem -> assertThat(problem.code()).isEqualTo("last_owner"));
        verify(repository, never()).remove(any(), any());
    }

    @Test
    void roleLostWhileWaitingForProjectLockCannotChangeAnotherMember() {
        UUID actor = UUID.randomUUID(); UUID project = UUID.randomUUID(); UUID target = UUID.randomUUID();
        when(repository.role(project, actor)).thenReturn(Optional.of(ProjectRole.OWNER),
                Optional.of(ProjectRole.MEMBER));
        when(repository.lockProject(project)).thenReturn(true);
        assertThatThrownBy(() -> service.changeRole(actor, project, target, new RoleInput(ProjectRole.VIEWER)))
                .isInstanceOfSatisfying(ProjectProblem.class,
                        problem -> assertThat(problem.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(repository, never()).changeRole(any(), any(), any());
    }
}
