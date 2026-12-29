package com.api.service;

import com.api.controller.DeploymentController;
import com.api.dto.response.DeploymentAcceptedResponse;
import com.api.entity.enums.DeploymentStatus;
import com.api.exception.GlobalExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DeploymentRollbackExecutionTest {

    private DeploymentService deploymentService;
    private DeploymentDispatchService dispatchService;
    private DeploymentAsyncService asyncService;
    private DeploymentRollbackService rollbackService;
    private DeploymentLogsService logsService;

    private DeploymentPollingService pollingService;
    private DeploymentExecutionService executionService;

    private MockMvc mockMvc;

    private UsernamePasswordAuthenticationToken authentication;

    @BeforeEach
    void setUp() {

        deploymentService =
                mock(DeploymentService.class);

        dispatchService =
                mock(DeploymentDispatchService.class);

        asyncService =
                mock(DeploymentAsyncService.class);

        rollbackService =
                mock(DeploymentRollbackService.class);

        logsService =
                mock(DeploymentLogsService.class);

        pollingService =
                mock(DeploymentPollingService.class);

        executionService =
                mock(DeploymentExecutionService.class);

        DeploymentController controller =
                new DeploymentController(
                        deploymentService,
                        dispatchService,
                        asyncService,
                        rollbackService,
                        logsService
                );

        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(
                        new GlobalExceptionHandler()
                )
                .build();

        authentication =
                new UsernamePasswordAuthenticationToken(
                        1L,
                        null,
                        List.of()
                );
    }

    @Test
    void shouldAcceptAndScheduleSelectedRestore() throws Exception {

        var response = new DeploymentAcceptedResponse(
                21L, 10L, "new-restore", "selected-image",
                DeploymentStatus.ROLLBACK, true, "Restore registered."
        );

        when(rollbackService.restore(1L, 20L)).thenReturn(response);

        mockMvc.perform(
                post("/api/deployments/20/restore")
                        .principal(authentication)
        )
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(21))
                .andExpect(jsonPath("$.imageTag").value("selected-image"))
                .andExpect(jsonPath("$.rollback").value(true))
                .andExpect(jsonPath("$.status").value("ROLLBACK"));

        var order = inOrder(rollbackService, asyncService);
        order.verify(rollbackService).restore(1L, 20L);
        order.verify(asyncService).executeRollback(1L, 21L);
        verifyNoMoreInteractions(rollbackService, asyncService);
        verifyNoInteractions(dispatchService);
    }

    @Test
    void shouldRejectUnauthenticatedRestore() throws Exception {

        mockMvc.perform(post("/api/deployments/20/restore"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(rollbackService, asyncService);
    }

    @Test
    void shouldRejectUnauthorizedRestore() throws Exception {

        when(rollbackService.restore(1L, 20L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Access denied."
                ));

        mockMvc.perform(
                post("/api/deployments/20/restore").principal(authentication)
        ).andExpect(status().isForbidden());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldNotScheduleRestoreOnConflict() throws Exception {

        when(rollbackService.restore(1L, 20L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.CONFLICT, "An active deployment already exists."
                ));

        mockMvc.perform(
                post("/api/deployments/20/restore").principal(authentication)
        ).andExpect(status().isConflict());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldAcceptAndScheduleRollback()
            throws Exception {

        var response = createRollbackResponse();

        when(rollbackService.rollback(1L, 20L))
                .thenReturn(response);

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(21))
                .andExpect(jsonPath("$.applicationId").value(10))
                .andExpect(jsonPath("$.rollback").value(true))
                .andExpect(jsonPath("$.status").value("ROLLBACK"))
                .andExpect(jsonPath("$.imageTag").value("deploy-previous"));

        var order = inOrder(
                rollbackService,
                asyncService
        );

        order.verify(rollbackService)
                .rollback(1L, 20L);

        order.verify(asyncService)
                .executeRollback(1L, 21L);
    }

    @Test
    void shouldExecuteNewRollbackInsteadOfOriginalDeployment()
            throws Exception {

        when(rollbackService.rollback(1L, 20L))
                .thenReturn(createRollbackResponse());

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isAccepted());

        verify(asyncService)
                .executeRollback(1L, 21L);

        verify(asyncService, never())
                .executeRollback(1L, 20L);
    }

    @Test
    void shouldNotDispatchGithubWorkflowForRollback()
            throws Exception {

        when(rollbackService.rollback(1L, 20L))
                .thenReturn(createRollbackResponse());

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isAccepted());

        verifyNoInteractions(dispatchService);

        verify(asyncService, never())
                .monitor(anyLong(), anyLong());

        verify(asyncService)
                .executeRollback(1L, 21L);
    }

    @Test
    void shouldRejectUnauthenticatedRollback()
            throws Exception {

        mockMvc.perform(
                post("/api/deployments/20/rollback")
        )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(
                rollbackService,
                asyncService
        );
    }

    @Test
    void shouldRejectRollbackFromAnotherUser()
            throws Exception {

        when(rollbackService.rollback(1L, 20L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Access denied."
                ));

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isForbidden());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldRejectRollbackWithoutPreviousVersion()
            throws Exception {

        when(rollbackService.rollback(1L, 20L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "No previous successful deployment found."
                ));

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isConflict());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldRejectRollbackDuringActiveDeployment()
            throws Exception {

        when(rollbackService.rollback(1L, 20L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "An active deployment already exists."
                ));

        mockMvc.perform(
                post("/api/deployments/20/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isConflict());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldRejectRollbackForMissingDeployment()
            throws Exception {

        when(rollbackService.rollback(1L, 999L))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Deployment not found."
                ));

        mockMvc.perform(
                post("/api/deployments/999/rollback")
                        .principal(authentication)
        )
                .andExpect(status().isNotFound());

        verifyNoInteractions(asyncService);
    }

    @Test
    void shouldDelegateRollbackToExecutionService() {

        DeploymentAsyncService service =
                new DeploymentAsyncService(
                        pollingService,
                        executionService
                );

        service.executeRollback(1L, 21L);

        verify(executionService, times(1))
                .execute(1L, 21L);

        verifyNoInteractions(pollingService);
    }

    @Test
    void shouldPreserveNormalDeploymentMonitoring() {

        DeploymentAsyncService service =
                new DeploymentAsyncService(
                        pollingService,
                        executionService
                );

        service.monitor(1L, 20L);

        verify(pollingService, times(1))
                .monitorDeployment(1L, 20L);

        verifyNoInteractions(executionService);
    }

    private DeploymentAcceptedResponse createRollbackResponse() {

        return new DeploymentAcceptedResponse(
                21L,
                10L,
                "rollback-deployment",
                "deploy-previous",
                DeploymentStatus.ROLLBACK,
                true,
                "Rollback registered."
        );
    }
}