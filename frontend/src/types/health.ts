export interface JavaHealth {
  service: 'backend-java'
  timestamp: string
  status: 'UP'
}

export type JavaReadiness = JavaHealth & { checks: { postgresql: 'UP' } }
  | (Omit<JavaHealth, 'status'> & { status: 'DOWN'; checks: { postgresql: 'DOWN' } })
