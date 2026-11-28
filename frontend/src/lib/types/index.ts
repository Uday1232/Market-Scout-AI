export type Role = 'ADMIN' | 'VIEWER';

export interface User {
  id: string;
  email: string;
  role: Role;
  workspaceId: string;
  demoWorkspace?: boolean;
  isDemo?: boolean;
  createdAt?: string;
}

export type UrlStatus =
  | 'PENDING'
  | 'SUCCESS'
  | 'UNCHANGED'
  | 'BLOCKED_BY_WAF'
  | 'DISALLOWED_BY_ROBOTS'
  | 'FETCH_FAILED'
  | 'EXTRACTION_FAILED'
  | 'NEEDS_REVIEW';

export interface MonitoredUrl {
  id: string;
  competitorId: string;
  url: string;
  pageType: string;
  scanFrequency: string;
  status: UrlStatus;
  active: boolean;
  lastCrawledAt: string | null;
  lastContentHash: string | null;
  consecutiveFailures: number;
  createdAt: string;
}

export interface Competitor {
  id: string;
  name: string;
  domain: string;
  createdAt: string;
  urls: MonitoredUrl[];
}

export type JobStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';

export interface JobStatusResponse {
  id?: string;
  jobId?: string;
  monitoredUrlId: string;
  status: JobStatus;
  urlStatus?: string;
  finishedAt?: string | null;
  errorMessage?: string | null;
}

export interface DashboardSummary {
  monitoredUrls: number;
  competitors: number;
  confirmedHighChanges: number;
  needsReview: number;
  crawlsThisMonth: number;
  unchangedCrawls: number;
}

export interface PricingTier {
  id?: string;
  tierKey?: string;
  tierName: string;
  tierRank: number;
  monthlyPrice?: number | null;
  annualMonthlyPrice?: number | null;
  priceAmount?: number | null;
  currency?: string | null;
  pricingModel?: string | null;
  priceText?: string | null;
  billingPeriod?: string | null;
  features?: string[];
  hasUnconfirmedChange?: boolean;
  changeSeverity?: string | null;
}

export interface LatestChangeSummary {
  changeEventId: string;
  severity: string;
  summaryText: string;
  detectedAt: string;
}

export interface CompetitorPricingMatrix {
  competitorId: string;
  competitorName: string;
  domain: string;
  urlId?: string;
  url?: string;
  tiers: PricingTier[];
  latestChange?: LatestChangeSummary | null;
}

export interface PricingMatrixResponse {
  competitors: CompetitorPricingMatrix[];
}

export interface PriceTrendPoint {
  timestamp?: string;
  date?: string;
  price: number;
  tierName?: string;
}

export interface PriceTrendSeries {
  competitorId: string;
  competitorName: string;
  currency: string;
  points?: PriceTrendPoint[];
  dataPoints?: PriceTrendPoint[];
}

export interface PriceTrendsResponse {
  rank: 'ENTRY' | 'MID' | 'TOP';
  months: number;
  series: PriceTrendSeries[];
}

export type Severity = 'HIGH' | 'MEDIUM' | 'LOW';
export type ChangeState = 'CONFIRMED' | 'NEEDS_REVIEW' | 'DISMISSED';

export interface ChangeEventListItem {
  id: string;
  monitoredUrlId: string;
  competitorName: string;
  url: string;
  severity: Severity;
  state: ChangeState;
  summaryText: string;
  read: boolean;
  detectedAt: string;
}

export interface ChangeFeedResponse {
  items: ChangeEventListItem[];
  nextCursor: string | null;
  hasMore: boolean;
}

export interface TierDiff {
  tierName: string;
  status: 'ADDED' | 'REMOVED' | 'CHANGED' | 'UNCHANGED';
  oldPrice: number | null;
  newPrice: number | null;
  currency: string | null;
  billingPeriod: string | null;
  featuresAdded: string[];
  featuresRemoved: string[];
  priceDeltaPercent: number | null;
  isPriceIncrease: boolean | null;
}

export interface Anomaly {
  type: string;
  description: string;
  severity: string;
}

export interface ChangeDiff {
  tierDiffs: TierDiff[];
  anomalies: Anomaly[];
}

export interface ChangeEventDetail extends ChangeEventListItem {
  previousSnapshotTimestamp: string | null;
  currentSnapshotTimestamp: string;
  diff: ChangeDiff;
}

export interface AlertChannel {
  id: string;
  type: 'SLACK' | 'DISCORD';
  label: string;
  webhookHost: string;
  maskedWebhookUrl: string;
  minSeverity: Severity;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface TeamMember {
  id: string;
  email: string;
  role: Role;
  createdAt: string;
}

export interface CreateMemberResponse extends TeamMember {
  oneTimePassword?: string;
}

export interface ApiProblem {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
}

export type DemoScenarioStep = 'reset' | 'price-drop' | 'add-feature' | 'remove-feature';

export interface DemoScenarioResponse {
  jobId: string;
  step: DemoScenarioStep;
  status: string;
  message: string;
}

