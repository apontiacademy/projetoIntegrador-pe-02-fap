import assert from 'node:assert/strict';
import test from 'node:test';
import { describeLogsError, getActionsUrl, getDeploymentDiagnostic, getStepState } from '../src/utils/deploymentDiagnostics.js';

test('existing remote failure marks the remote phase and never assumes registry publication', () => {
  const diagnostic = getDeploymentDiagnostic({ errorMessage: 'Remote deployment execution failed.' });
  const app = { status: 'Erro', currentStep: 0, diagnostic };
  assert.equal(diagnostic.title, 'Falha na execução remota do deploy');
  assert.deepEqual([1, 2, 3, 4, 5].map((step) => getStepState(app, step)),
    ['completed', 'completed', 'unknown', 'failed', 'unknown']);
});

test('dispatch failure does not claim the workflow was actually started', () => {
  const diagnostic = getDeploymentDiagnostic({ errorMessage: 'GitHub workflow dispatch failed or could not be confirmed.' });
  const app = { status: 'Erro', diagnostic };
  assert.equal(getStepState(app, 1), 'failed');
  assert.equal(getStepState(app, 2), 'unknown');
});

test('backend phase messages support distinct diagnostics', () => {
  const pull = getDeploymentDiagnostic({ errorMessage: 'Remote image pull failed.' });
  const start = getDeploymentDiagnostic({ errorMessage: 'Remote container startup failed.' });
  const validation = getDeploymentDiagnostic({ errorMessage: 'Remote container validation failed.' });
  assert.notEqual(pull.title, start.title);
  assert.equal(pull.confirmedThrough, 2);
  assert.equal(start.confirmedThrough, 3);
  assert.equal(validation.step, 5);
  assert.equal(validation.confirmedThrough, 4);
});

test('SSH failure has its own safe guidance', () => {
  const diagnostic = getDeploymentDiagnostic({ errorMessage: 'Secure SSH connection failed.' });
  assert.equal(diagnostic.step, 4);
  assert.match(diagnostic.title, /SSH/);
});

test('unknown message and missing diagnosis do not expose raw text or infer a stage', () => {
  for (const errorMessage of [null, 'secret-token-should-not-display', 'constructor', '__proto__']) {
    const diagnostic = getDeploymentDiagnostic({ errorMessage });
    assert.equal(diagnostic.technicalMessage, null);
    assert.equal(diagnostic.step, null);
    assert.equal(getStepState({ status: 'Erro', diagnostic }, 1), 'unknown');
    assert.ok(!JSON.stringify(diagnostic).includes('secret-token-should-not-display'));
  }
});

test('history unavailable does not imply a failed or successful specific step', () => {
  const diagnostic = getDeploymentDiagnostic({ errorMessage: 'Remote image pull failed.' });
  assert.equal(getStepState({ status: 'Erro', diagnostic, deploymentsLoadError: true }, 4), 'unknown');
});

test('rollback does not claim a fresh workflow ran', () => {
  const diagnostic = getDeploymentDiagnostic({ errorMessage: 'Remote image pull failed.', isRollback: true });
  assert.equal(diagnostic.confirmedThrough, 0);
});

test('in-progress, stopped and successful statuses remain distinct', () => {
  assert.equal(getStepState({ status: 'Buildando', currentStep: 2 }, 2), 'running');
  assert.equal(getStepState({ status: 'Publicando', currentStep: 4 }, 3), 'unknown');
  assert.equal(getStepState({ status: 'Publicando', currentStep: 4 }, 4), 'running');
  assert.equal(getStepState({ status: 'Online', currentStep: 5 }, 5), 'completed');
  assert.equal(getStepState({ status: 'Parada', currentStep: 0 }, 5), 'inactive');
});

test('Actions links use the fixed github.com origin and reject unsafe paths', () => {
  assert.equal(getActionsUrl('alexsabrasil', 'fullfast-demo-app'),
    'https://github.com/alexsabrasil/fullfast-demo-app/actions');
  assert.equal(getActionsUrl('evil.example/path', 'app'), null);
  assert.equal(getActionsUrl('owner', '..'), null);
});

test('log errors receive safe messages rather than raw Axios response', () => {
  assert.match(describeLogsError(502), /servidor de execução/);
  assert.match(describeLogsError(403), /sessão/);
  assert.match(describeLogsError(404), /não encontrados/);
});
