import { useOutletContext } from 'react-router-dom'
import type { Application, Deployment, ProjectStatus } from '../../types'

export interface ProjectContext {
  app: Application
  deployments: Deployment[]
  status: ProjectStatus
  reload: () => Promise<void>
}

export function useProject() {
  return useOutletContext<ProjectContext>()
}