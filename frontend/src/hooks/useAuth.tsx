import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from 'react'

import * as authService from '@/services/auth'
import type { Session, UserInfo } from '@/services/auth'
import { configureAuth } from '@/services/http'

/** How the last session ended, which decides where the next sign-in lands. */
export type SessionEnd = 'signed-out' | 'expired' | null

interface AuthContextValue {
  user: UserInfo | null
  /**
   * 'signed-out' when the user chose to sign out: the next person to sign in
   * starts at the dashboard, not on the page the previous person had open.
   * 'expired' when the server rejected the token: after signing in again the
   * same person is taken back to what they were doing.
   */
  sessionEnd: SessionEnd
  login: (phone: string, password: string) => Promise<void>
  /** Signs in with a session the server has already issued (a clinic just registered). */
  startSession: (session: Session) => void
  logout: () => void
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const [session, setSession] = useState<Session | null>(() => authService.loadSession())
  const [sessionEnd, setSessionEnd] = useState<SessionEnd>(null)
  const sessionRef = useRef(session)
  sessionRef.current = session

  const endSession = useCallback(
    (reason: Exclude<SessionEnd, null>) => {
      authService.clearSession()
      setSessionEnd(reason)
      setSession(null)
      // Never leave one user's patient data cached for the next sign-in.
      queryClient.clear()
    },
    [queryClient],
  )

  const logout = useCallback(() => endSession('signed-out'), [endSession])

  const startSession = useCallback(
    (next: Session) => {
      queryClient.clear()
      authService.saveSession(next)
      setSession(next)
    },
    [queryClient],
  )

  const login = useCallback(
    async (phone: string, password: string) => startSession(await authService.login(phone, password)),
    [startSession],
  )

  // Give the HTTP layer the current token and a way to end an expired session.
  // Done during render, not in an effect: child queries can fire before a
  // parent effect runs, and they must already find the token.
  configureAuth({
    getToken: () => sessionRef.current?.accessToken ?? null,
    onUnauthorized: () => endSession('expired'),
  })

  const value = useMemo<AuthContextValue>(
    () => ({ user: session?.user ?? null, sessionEnd, login, startSession, logout }),
    [session, sessionEnd, login, startSession, logout],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used inside AuthProvider')
  return context
}
