/*
 * Mirrors the backend DTOs. Kept hand-written rather than generated so the shapes the UI
 * actually consumes stay small and readable.
 */

/** Palette slots. Matches MessagingSystem.colorKey() on the server. */
export type ColorKey = 'amber' | 'violet' | 'ember' | 'coral' | 'sky' | 'steel' | 'lime'

/* ------------------------------------------------------------------ Scan */

export interface ScanRequest {
  projectPath: string
  clearFirst?: boolean
}

export interface SystemBreakdown {
  system: string
  displayName: string
  colorKey: ColorKey
  definingFiles: number
  usingFiles: number
  viaWrapperFiles: number
}

export interface ScanResponse {
  success: boolean
  message?: string
  projectPath?: string
  projectName?: string
  scannedAt?: string
  durationMillis?: number
  javaFilesScanned?: number
  configFilesScanned?: number
  buildFilesScanned?: number
  filesWithFindings?: number
  evidenceCount?: number
  linkCount?: number
  wrapperCount?: number
  wrapperUsageCount?: number
  destinationCount?: number
  systems?: SystemBreakdown[]
}

export type ScanPhase =
  | 'CLEARING'
  | 'PARSING_JAVA'
  | 'SCANNING_CONFIG'
  | 'SCANNING_BUILD'
  | 'DETECTING_WRAPPERS'
  | 'RESOLVING_WRAPPER_USAGE'
  | 'WRITING_GRAPH'
  | 'COMPLETE'
  | 'ERROR'

export interface ScanProgressEvent {
  phase: ScanPhase
  fileName: string
  filePath: string
  fileIndex: number
  totalFiles: number
  filesWithFindings: number
  evidenceFound: number
  wrappersFound: number
  result?: ScanResponse
  error?: string
  timestamp: string
}

/* ------------------------------------------------------------------ Query */

export interface PreCannedQuery {
  id: string
  name: string
  description: string
  category: string
  cypher: string
}

export interface QueryResponse {
  success: boolean
  error?: string
  columns?: string[]
  rows?: Record<string, unknown>[]
  rowCount?: number
  executionTimeMillis?: number
}

/* ------------------------------------------------------------------ Stats */

export interface SystemStat {
  system: string
  displayName: string
  vendor: string
  category: string
  colorKey: ColorKey
  description: string
  definingFiles: number
  usingFiles: number
  viaWrapperFiles: number
  destinations: number
  wrappers: number
}

export interface HotspotStat {
  path: string
  fileName: string
  module: string
  systemCount: number
  systems: string[]
}

export interface WrapperStat {
  fqn: string
  simpleName: string
  kind: string
  path: string
  dependentFiles: number
  wraps: string[]
}

export interface EvidenceStat {
  kind: string
  count: number
}

export interface ModuleStat {
  module: string
  fileCount: number
  systems: string[]
}

export interface StatsResponse {
  projectCount: number
  fileCount: number
  systemCount: number
  wrapperCount: number
  destinationCount: number
  evidenceCount: number
  systems: SystemStat[]
  hotspots: HotspotStat[]
  topWrappers: WrapperStat[]
  evidenceBreakdown: EvidenceStat[]
  modules: ModuleStat[]
}

/* ------------------------------------------------------------------ Topology */

export type TopologyNodeType = 'SYSTEM' | 'WRAPPER' | 'MODULE'
export type TopologyEdgeKind = 'DEFINES' | 'USES' | 'VIA_WRAPPER' | 'WRAPS'

export interface TopologyNode {
  id: string
  label: string
  type: TopologyNodeType
  colorKey: ColorKey
  weight: number
  detail: string
}

export interface TopologyEdge {
  source: string
  target: string
  kind: TopologyEdgeKind
  weight: number
}

export interface TopologyResponse {
  nodes: TopologyNode[]
  edges: TopologyEdge[]
}

/* ------------------------------------------------------------------ Files */

export interface FileFinding {
  lineNumber: number
  system: string
  role: string
  kind: string
  detail: string
}

export interface FileContentResponse {
  path: string
  fileName: string
  content: string
  lineCount: number
  highlightLines: number[]
  findings: FileFinding[]
}

export interface HealthResponse {
  status: string
  database: string
  fileCount?: number
  error?: string
}

/* ------------------------------------------------------------------ Report */

export interface ReportEvidence {
  kind: string
  role: string
  detail: string
  line: number
  snippet: string
}

export interface ReportFileEntry {
  path: string
  fileName: string
  module: string
  fqn: string
  packageName: string
  fileType: string
  confidence: number
  /** "direct" or "via wrapper" — decides whether a broker change touches this file. */
  access: string
  viaWrappers: string[]
  topEvidence: string
  evidence: ReportEvidence[]
  destinations: string[]
}

export interface ReportDestination {
  name: string
  kind: string
  referencedByFiles: number
  modules: string[]
}

export interface ReportSystem {
  system: string
  displayName: string
  vendor: string
  category: string
  colorKey: ColorKey
  description: string
  definingCount: number
  usingCount: number
  viaWrapperCount: number
  definingFiles: ReportFileEntry[]
  usingFiles: ReportFileEntry[]
  destinations: ReportDestination[]
}

export interface ReportDependent {
  path: string
  fileName: string
  module: string
  callCount: number
  firstLine: number
}

export interface ReportWrapper {
  fqn: string
  simpleName: string
  kind: string
  path: string
  module: string
  confidence: number
  wraps: string[]
  apiMethods: string[]
  dependentCount: number
  dependents: ReportDependent[]
}

export interface ReportEndpoint {
  system: string
  endpoint: string
  fileName: string
  fileType: string
  module: string
  line: number
  path: string
}

export interface ReportHotspot {
  path: string
  fileName: string
  module: string
  systems: string[]
}

export interface ReportLeak {
  path: string
  fileName: string
  module: string
  system: string
  wrapper: string
  directUsage: string
}

export interface ReportSummary {
  systemsCovered: number
  definingFiles: number
  usingFiles: number
  viaWrapperFiles: number
  wrappers: number
  destinations: number
  modules: number
  hardcodedEndpoints: number
  multiSystemFiles: number
  leakyAbstractions: number
}

export interface ReportProject {
  name: string
  rootPath: string
  scannedAt: string
  filesWithFindings: number
}

export interface ReportResponse {
  generatedAt: string
  projects: ReportProject[]
  summary: ReportSummary
  systems: ReportSystem[]
  wrappers: ReportWrapper[]
  hardcodedEndpoints: ReportEndpoint[]
  multiSystemFiles: ReportHotspot[]
  leakyAbstractions: ReportLeak[]
}

export interface ReportOptions {
  systems: string[]
  minConfidence: number
  includeEvidence: boolean
}
