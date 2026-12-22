import { createContext, ReactNode, useContext, useEffect, useState } from 'react';

export interface AuthSession {
  accessToken: string;
  actorType: 'STAFF' | 'CITIZEN';
  profile: Record<string, unknown>;
}

interface AuthContextValue {
  session: AuthSession | null;
  ready: boolean;
  setSession: (session: AuthSession | null) => void;
  logout: () => void;
}

const STORAGE_KEY = 'nmc_eauction_session';

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSessionState] = useState<AuthSession | null>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? (JSON.parse(raw) as AuthSession) : null;
    } catch {
      return null;
    }
  });
  const [ready, setReady] = useState(false);

  const setSession = (next: AuthSession | null) => {
    setSessionState(next);
    if (next) {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
    } else {
      localStorage.removeItem(STORAGE_KEY);
    }
  };

  const logout = () => setSession(null);

  useEffect(() => {
    if (!session?.accessToken) {
      setReady(true);
      return;
    }

    fetch('/api/v1/auth/me', {
      headers: { Authorization: `Bearer ${session.accessToken}` },
    })
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error('Expired'))))
      .then((profile: Record<string, unknown>) => {
        setSession({
          accessToken: session.accessToken,
          actorType: (profile.actorType as 'STAFF' | 'CITIZEN') ?? session.actorType,
          profile,
        });
      })
      .catch(() => {
        setSession(null);
      })
      .finally(() => setReady(true));
  }, []);

  return (
    <AuthContext.Provider value={{ session, ready, setSession, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used within AuthProvider');
  return ctx;
}
