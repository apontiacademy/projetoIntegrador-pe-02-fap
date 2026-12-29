// DeploymentResponse exposes safe backend messages, but not a structured failedStep.
// Map only confirmed, fixed messages; never render unknown exception text or secrets.
const REMOTE_HINT = 'Confira a disponibilidade da imagem no GHCR e solicite ao responsável pela VPS a verificação da conexão SSH. Tente novamente após a correção.';

const definitions = {
  'GitHub workflow dispatch failed or could not be confirmed.': {
    title: 'Falha no disparo ou na confirmação do workflow',
    guidance: 'Confira o repositório, a branch, o arquivo de workflow e as permissões no GitHub. Verifique o histórico do Actions antes de tentar novamente.',
    step: 1, confirmedThrough: 0,
  },
  'GitHub workflow did not complete successfully.': {
    title: 'O workflow do GitHub não foi concluído com sucesso',
    guidance: 'Abra o GitHub Actions e revise os resultados dos jobs de build, testes e publicação.',
    step: 2, confirmedThrough: 1,
  },
  'GitHub workflow monitoring timed out.': {
    title: 'Tempo limite no monitoramento do workflow',
    guidance: 'Confira se a execução ainda está em andamento no GitHub Actions. Não dispare outra execução antes de confirmar o resultado.',
    step: 2, confirmedThrough: 1,
  },
  'Deployment monitoring was interrupted.': {
    title: 'Monitoramento do deploy interrompido',
    guidance: 'Confira a execução no GitHub Actions e atualize o status antes de tentar novamente.',
    step: 2, confirmedThrough: 0,
  },
  'Deployment monitoring failed.': {
    title: 'Falha ao monitorar o deploy',
    guidance: 'Confira o histórico do GitHub Actions e a disponibilidade da integração.',
    step: 2, confirmedThrough: 0,
  },
  'Remote deployment execution failed.': {
    title: 'Falha na execução remota do deploy',
    guidance: REMOTE_HINT,
    step: 4, confirmedThrough: 2,
  },
  'Remote deployment was interrupted.': {
    title: 'Execução remota interrompida',
    guidance: REMOTE_HINT,
    step: 4, confirmedThrough: 2,
  },
  'Secure SSH connection failed.': {
    title: 'Falha na conexão SSH com a VPS',
    guidance: 'Solicite ao responsável a verificação do servidor SSH, da chave autorizada e da identidade do host. Não desative a validação de host.',
    step: 4, confirmedThrough: 2,
  },
  'Remote deployment preparation failed.': {
    title: 'Falha ao preparar o deploy remoto',
    guidance: 'Confira a configuração do projeto e as variáveis de ambiente sem compartilhar valores secretos.',
    step: 4, confirmedThrough: 2,
  },
  'Remote image pull failed.': {
    title: 'Falha ao obter a imagem do GHCR',
    guidance: 'Confira se a tag foi publicada, se a VPS possui acesso ao registro e se a conexão SSH está disponível.',
    step: 4, confirmedThrough: 2,
  },
  'Remote environment preparation failed.': {
    title: 'Falha ao preparar o ambiente na VPS',
    guidance: 'Confira as variáveis e solicite a verificação do acesso SFTP e das permissões da pasta do projeto.',
    step: 4, confirmedThrough: 3,
  },
  'Remote container replacement failed.': {
    title: 'Falha ao substituir o container anterior',
    guidance: 'Solicite a verificação do estado do container e do Docker no servidor de execução.',
    step: 4, confirmedThrough: 3,
  },
  'Remote container startup failed.': {
    title: 'Falha ao iniciar o container',
    guidance: 'Confira a imagem, a porta interna e as variáveis. Solicite a verificação da rede e das portas na VPS, se necessário.',
    step: 4, confirmedThrough: 3,
  },
  'Remote container validation failed.': {
    title: 'O container não permaneceu em execução',
    guidance: 'Consulte os logs do container e revise a configuração de inicialização, as portas e as variáveis.',
    step: 5, confirmedThrough: 4,
  },
};

export function getDeploymentDiagnostic(deployment) {
  const message = typeof deployment?.errorMessage === 'string' ? deployment.errorMessage.trim() : '';
  const known = Object.hasOwn(definitions, message) ? definitions[message] : null;
  if (!known) {
    return {
      title: 'O deploy não foi concluído',
      guidance: 'A API não forneceu uma causa reconhecida. Consulte o histórico, o GitHub Actions e os logs disponíveis. Solicite suporte se necessário.',
      step: null, confirmedThrough: 0, technicalMessage: null,
    };
  }
  // Rollback does not dispatch a fresh GitHub workflow.
  return {
    ...known,
    confirmedThrough: deployment?.isRollback || deployment?.rollback ? 0 : known.confirmedThrough,
    technicalMessage: message,
  };
}

export function getStepState({ status, currentStep, diagnostic, deploymentsLoadError }, step) {
  if (status === 'Erro') {
    if (!diagnostic || deploymentsLoadError) return 'unknown';
    if (step === diagnostic.step) return 'failed';
    return step <= diagnostic.confirmedThrough ? 'completed' : 'unknown';
  }
  if (status === 'Online') return 'completed';
  if (status === 'Parada') return 'inactive';
  if (['Em fila', 'Buildando', 'Publicando'].includes(status)) {
    if (step === currentStep) return 'running';
    // DEPLOYING confirms GitHub workflow success, not a successful registry pull.
    if (currentStep === 4 && step === 3) return 'unknown';
    return step < currentStep ? 'completed' : 'pending';
  }
  return 'pending';
}

export function getActionsUrl(owner, repo) {
  if (typeof owner !== 'string' || typeof repo !== 'string'
      || !/^[a-zA-Z0-9_.-]+$/.test(owner) || !/^[a-zA-Z0-9_.-]+$/.test(repo)
      || ['.', '..'].includes(owner) || ['.', '..'].includes(repo)) return null;
  return `https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/actions`;
}

export function describeLogsError(status) {
  if (status === 401 || status === 403) return 'Não foi possível acessar os logs com esta sessão.';
  if (status === 404) return 'Aplicação ou logs não encontrados.';
  if (status === 400) return 'A quantidade de linhas solicitada não foi aceita.';
  return 'Não foi possível obter os logs do servidor de execução. O container pode não ter sido criado ou a integração pode estar indisponível.';
}
