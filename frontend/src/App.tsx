import { Navigate, Route, Routes } from 'react-router-dom'
import ProtectedRoute from './auth/ProtectedRoute'
import Layout from './components/Layout'
import LoginPage from './pages/LoginPage'
import ProjectsPage from './pages/ProjectsPage'
import NewProjectPage from './pages/NewProjectPage'
import ProjectLayout from './pages/project/ProjectLayout'
import OverviewTab from './pages/project/OverviewTab'
import VariablesTab from './pages/project/VariablesTab'
import HistoryTab from './pages/project/HistoryTab'
import LogsTab from './pages/project/LogsTab'
import SettingsTab from './pages/project/SettingsTab'
import AuthCallbackPage from './pages/AuthCallbackPage'

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/auth/callback" element={<AuthCallbackPage />} />
      <Route element={<ProtectedRoute />}>
        <Route element={<Layout />}>
          <Route index element={<Navigate to="/projetos" replace />} />
          <Route path="projetos" element={<ProjectsPage />} />
          <Route path="projetos/novo" element={<NewProjectPage />} />
          <Route path="projetos/:id" element={<ProjectLayout />}>
            <Route index element={<OverviewTab />} />
            <Route path="variaveis" element={<VariablesTab />} />
            <Route path="historico" element={<HistoryTab />} />
            <Route path="logs" element={<LogsTab />} />
            <Route path="configuracoes" element={<SettingsTab />} />
          </Route>
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/projetos" replace />} />
    </Routes>
  )
}