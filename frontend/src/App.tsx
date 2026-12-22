import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router'
import { AuthProvider } from './context/AuthContext'
import { useAuth } from './hooks/useAuth'
import AppLayout from './layouts/AppLayout'
import AuthPage from './pages/AuthPage'
import VerificationPage from './pages/VerificationPage'
import FilesPage from './pages/FilesPage'
import GroupsPage from './pages/GroupsPage'
import ProfilePage from './pages/ProfilePage'
import AuditPage from './pages/AuditPage'
import { NotFoundPage } from './pages/WorkspacePages'

export function AuthRoutes() {
  const { state } = useAuth()
  if (state.kind === 'challenge' || state.kind === 'onboarding') {
    const path = state.kind === 'challenge' ? '/auth/challenge' : '/auth/telegram'
    return (
      <Routes>
        <Route path={path} element={<VerificationPage />} />
        <Route path="*" element={<Navigate to={path} replace />} />
      </Routes>
    )
  }
  if (state.kind !== 'session') {
    return (
      <Routes>
        <Route path="/login" element={<AuthPage key="login" />} />
        <Route path="/register" element={<AuthPage key="register" register />} />
        <Route path="*" element={<Navigate to="/login" replace />} />
      </Routes>
    )
  }
  return (
    <Routes>
      {['/', '/login', '/register', '/auth/*'].map(path =>
        <Route key={path} path={path} element={<Navigate to="/files" replace />} />
      )}
      <Route element={<AppLayout />}>
        <Route path="/files" element={<FilesPage />} />
        <Route path="/files/:folderId" element={<FilesPage />} />
        <Route path="/groups" element={<GroupsPage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/admin/audit" element={(state.role === 'SECURITY_ADMIN' || state.auditAllowed)
          ? <AuditPage /> : <section role="alert">
            <h1>Доступ ограничен</h1>
            <p>Журнал доступен только администратору безопасности.</p>
            <Link to="/files">К файлам</Link>
          </section>} />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default function App() {
  return <BrowserRouter><AuthProvider><AuthRoutes /></AuthProvider></BrowserRouter>
}
