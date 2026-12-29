package com.api.service;

import com.api.entity.Application;
import com.api.entity.Deployment;
import com.api.entity.User;
import com.api.entity.enums.ApplicationStatus;
import com.api.entity.enums.DeploymentStatus;
import com.api.repository.ApplicationRepository;
import com.api.repository.DeploymentRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeploymentRestoreServiceTest {

    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final DeploymentRepository deployments = mock(DeploymentRepository.class);
    private final DeploymentRollbackService service =
        new DeploymentRollbackService(applications, deployments);

    private final Application application = mock(Application.class);
    private final User owner = mock(User.class);
    private final Deployment selected = new Deployment();

    @BeforeEach
    void setUp() {
        when(application.getId()).thenReturn(10L);
        when(application.getOwner()).thenReturn(owner);
        when(owner.getId()).thenReturn(1L);
        selected.setApplication(application);
        selected.setStatus(DeploymentStatus.SUCCEEDED);
        selected.setImageTag("deploy-selected");
        when(deployments.findById(2L)).thenReturn(Optional.of(selected));
        when(applications.findByIdAndOwnerIdForUpdate(10L, 1L))
            .thenReturn(Optional.of(application));
    }

    @Test
    void restoresSelectedImageWithoutAnyPreviousSuccess() {
        when(deployments.saveAndFlush(any(Deployment.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.restore(1L, 2L);

        assertEquals("deploy-selected", response.imageTag());
        assertEquals(DeploymentStatus.ROLLBACK, response.status());
        assertTrue(response.rollback());
        assertEquals(10L, response.applicationId());

        var captor = ArgumentCaptor.forClass(Deployment.class);
        verify(deployments).saveAndFlush(captor.capture());
        var registered = captor.getValue();
        assertNotSame(selected, registered);
        assertSame(application, registered.getApplication());
        assertNotNull(registered.getDeployId());
        assertEquals(DeploymentStatus.SUCCEEDED, selected.getStatus());
        assertEquals("deploy-selected", selected.getImageTag());
        verify(application).setStatus(ApplicationStatus.DEPLOYING);
        verify(applications).save(application);
        verify(deployments, never())
            .findFirstByApplicationIdAndIdLessThanAndStatusInOrderByIdDesc(
                anyLong(), anyLong(), anyCollection()
            );
    }

    @Test
    void alsoAcceptsLegacySuccessStatus() {
        selected.setStatus(DeploymentStatus.SUCCESS);
        when(deployments.saveAndFlush(any(Deployment.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals("deploy-selected", service.restore(1L, 2L).imageTag());
    }

    @Test
    void rejectsFailedVersion() {
        selected.setStatus(DeploymentStatus.FAILED);
        assertRejected(1L, 2L, HttpStatus.CONFLICT);
    }

    @Test
    void rejectsBlankImageTag() {
        selected.setImageTag(" ");
        assertRejected(1L, 2L, HttpStatus.CONFLICT);
    }

    @Test
    void rejectsOtherOwner() {
        assertRejected(99L, 2L, HttpStatus.FORBIDDEN);
        verifyNoInteractions(applications);
    }

    @Test
    void rejectsMissingDeployment() {
        assertRejected(1L, 999L, HttpStatus.NOT_FOUND);
        verifyNoInteractions(applications);
    }

    @Test
    void rejectsConcurrentDeployUnderApplicationLock() {
        var active = Set.of(
            DeploymentStatus.PENDING, DeploymentStatus.RUNNING, DeploymentStatus.ROLLBACK
        );
        when(deployments.existsByApplicationIdAndStatusIn(10L, active))
            .thenReturn(true);
        assertRejected(1L, 2L, HttpStatus.CONFLICT);
        var order = inOrder(applications, deployments);
        order.verify(applications).findByIdAndOwnerIdForUpdate(10L, 1L);
        order.verify(deployments).existsByApplicationIdAndStatusIn(10L, active);
    }

    private void assertRejected(Long userId, Long deploymentId, HttpStatus status) {
        var error = assertThrows(
            ResponseStatusException.class,
            () -> service.restore(userId, deploymentId)
        );
        assertEquals(status, error.getStatusCode());
        verify(deployments, never()).saveAndFlush(any(Deployment.class));
        verify(applications, never()).save(any(Application.class));
        verify(application, never()).setStatus(any(ApplicationStatus.class));
    }
}
