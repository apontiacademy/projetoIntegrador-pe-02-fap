export type DeployStatus =
  | 'QUEUED'
  | 'BUILDING'
  | 'PUBLISHING'
  | 'ONLINE'
  | 'COMPLETED'
  | 'ERROR'

// Status exibido do projeto: o do deploy mais recente (ou "não publicado").
export type ProjectStatus = 'NOT_PUBLISHED' | DeployStatus

export interface User {
  id: string
  name: string
  email: string
  role: string
}

export interface AuthResult extends User {
  token: string
}

export interface Application {
  id: string
  name: string
  slug: string
  repoOwner: string
  repoName: string
  branch: string
  workflowFile: string
  internalPort: number
  externalPort: number
  createdAt: string
}

export interface GitHubRepository {
  fullName: string
  isPrivate: boolean
  defaultBranch: string
}

export interface EnvKey {
  id: string
  key: string
  updatedAt: string
}

export interface Deployment {
  id: string
  deployNumber: number | null
  applicationId: string
  githubRunId: number | null
  gitRef: string
  imageTag: string | null
  status: DeployStatus
  rollback: boolean
  errorMessage: string | null
  startedAt: string
  finishedAt: string | null
}

export interface CreateApplicationInput {
  name: string
  slug: string
  repoOwner: string
  repoName: string
  branch: string
  workflowFile: string
  internalPort: number
}