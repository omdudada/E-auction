import { useEffect, useState } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { Division, HealthResponse, PortalLayout } from './components/PortalLayout';
import { AuctionItem } from './components/PublicAuctionsPanel';
import { AuthProvider } from './context/AuthContext';
import { AuctionsPage } from './pages/AuctionsPage';
import { BidderDashboardPage } from './pages/BidderDashboardPage';
import { GuidelinesPage } from './pages/GuidelinesPage';
import { HomePage } from './pages/HomePage';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';
import { StaffDashboardPage } from './pages/StaffDashboardPage';

function PortalRoutes() {
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [divisions, setDivisions] = useState<Division[]>([]);
  const [auctions, setAuctions] = useState<AuctionItem[]>([]);

  const fetchPublicAuctions = () => {
    fetch('/api/v1/auctions')
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error('HTTP error'))))
      .then((data: { auctions: AuctionItem[] }) => setAuctions(data.auctions ?? []))
      .catch(() => {});
  };

  useEffect(() => {
    fetch('/api/v1/health')
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error('HTTP error'))))
      .then((data: HealthResponse) => setHealth(data))
      .catch(() => {});

    fetch('/api/v1/masters/divisions')
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error('HTTP error'))))
      .then((data: { divisions: Division[] }) => setDivisions(data.divisions ?? []))
      .catch(() => {});

    fetchPublicAuctions();
  }, []);

  return (
    <PortalLayout health={health}>
      <Routes>
        <Route path="/" element={<HomePage divisions={divisions} auctions={auctions} />} />
        <Route
          path="/auctions"
          element={
            <AuctionsPage
              auctions={auctions}
              divisions={divisions}
              onRefreshAuctions={fetchPublicAuctions}
            />
          }
        />
        <Route path="/guidelines" element={<GuidelinesPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route
          path="/bidder/dashboard"
          element={
            <BidderDashboardPage
              auctions={auctions}
              onRefreshAuctions={fetchPublicAuctions}
            />
          }
        />
        <Route
          path="/staff/dashboard"
          element={
            <StaffDashboardPage
              divisions={divisions}
              onDataChanged={fetchPublicAuctions}
            />
          }
        />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </PortalLayout>
  );
}

export function App() {
  return (
    <AuthProvider>
      <BrowserRouter>
        <PortalRoutes />
      </BrowserRouter>
    </AuthProvider>
  );
}

export default App;
