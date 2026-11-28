import { useQuery } from '@tanstack/react-query';
import { apiFetch } from '../api/client';
import { CompetitorPricingMatrix, DashboardSummary, PriceTrendsResponse, PricingMatrixResponse } from '../types';

export function useDashboard(rank: 'ENTRY' | 'MID' | 'TOP' = 'ENTRY') {
  const summaryQuery = useQuery<DashboardSummary>({
    queryKey: ['dashboard', 'summary'],
    queryFn: () => apiFetch<DashboardSummary>('/dashboard/summary'),
  });

  const matrixQuery = useQuery<PricingMatrixResponse | CompetitorPricingMatrix[]>({
    queryKey: ['dashboard', 'matrix'],
    queryFn: () => apiFetch<PricingMatrixResponse | CompetitorPricingMatrix[]>('/dashboard/pricing-matrix'),
  });

  const trendsQuery = useQuery<PriceTrendsResponse>({
    queryKey: ['dashboard', 'trends', rank],
    queryFn: () => apiFetch<PriceTrendsResponse>(`/dashboard/price-trends?rank=${rank}&months=6`),
  });

  const matrixData: CompetitorPricingMatrix[] = Array.isArray(matrixQuery.data)
    ? matrixQuery.data
    : matrixQuery.data?.competitors || [];

  return {
    summary: summaryQuery.data,
    isSummaryLoading: summaryQuery.isLoading,
    summaryError: summaryQuery.error,

    matrix: matrixData,
    isMatrixLoading: matrixQuery.isLoading,
    matrixError: matrixQuery.error,

    trends: trendsQuery.data,
    isTrendsLoading: trendsQuery.isLoading,
    trendsError: trendsQuery.error,

    refetchAll: () => {
      summaryQuery.refetch();
      matrixQuery.refetch();
      trendsQuery.refetch();
    },
  };
}
