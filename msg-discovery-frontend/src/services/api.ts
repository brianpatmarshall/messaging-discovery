import axios from 'axios'
import type {
  FileContentResponse,
  HealthResponse,
  PreCannedQuery,
  QueryResponse,
  ScanRequest,
  ScanResponse,
  StatsResponse,
  TopologyResponse,
  ReportOptions,
  ReportResponse,
} from '../types'

/*
 * All calls go to /api. In development Vite proxies that to the backend; in Docker nginx
 * does. Either way the browser only ever sees a same-origin request, so there is no CORS
 * configuration to keep in sync between the two.
 */
const api = axios.create({
  baseURL: '/api',
  headers: { 'Content-Type': 'application/json' },
})

export async function scanProject(request: ScanRequest): Promise<ScanResponse> {
  const { data } = await api.post<ScanResponse>('/scan', request)
  return data
}

/** SSE endpoints are consumed with EventSource, which needs a URL rather than a client. */
export function scanStreamUrl(projectPath: string, clearFirst = true): string {
  const params = new URLSearchParams({ projectPath, clearFirst: String(clearFirst) })
  return `/api/scan/stream?${params.toString()}`
}

export async function clearProject(projectPath: string): Promise<void> {
  await api.delete('/scan', { params: { projectPath } })
}

export async function clearEverything(): Promise<void> {
  await api.delete('/scan/all')
}

export async function getPreCannedQueries(): Promise<PreCannedQuery[]> {
  const { data } = await api.get<PreCannedQuery[]>('/query/precanned')
  return data
}

export async function runPreCannedQuery(id: string): Promise<QueryResponse> {
  const { data } = await api.get<QueryResponse>(`/query/precanned/${id}`)
  return data
}

/*
 * A rejected query is a normal outcome, not an exception - the backend answers a bad
 * Cypher string with 400 and a readable message, and the console shows that message in
 * the results panel. Unwrapping it here keeps every caller from needing a try/catch.
 */
export async function runQuery(cypher: string): Promise<QueryResponse> {
  try {
    const { data } = await api.post<QueryResponse>('/query/execute', { cypher })
    return data
  } catch (error) {
    if (axios.isAxiosError(error) && error.response?.data) {
      return error.response.data as QueryResponse
    }
    return { success: false, error: error instanceof Error ? error.message : 'Query failed' }
  }
}

export async function getStats(): Promise<StatsResponse> {
  const { data } = await api.get<StatsResponse>('/stats')
  return data
}

export async function getTopology(): Promise<TopologyResponse> {
  const { data } = await api.get<TopologyResponse>('/stats/topology')
  return data
}

export async function getHealth(): Promise<HealthResponse> {
  const { data } = await api.get<HealthResponse>('/stats/health')
  return data
}

export async function getFileContent(path: string): Promise<FileContentResponse> {
  const { data } = await api.get<FileContentResponse>('/files/content', { params: { path } })
  return data
}

/* ------------------------------------------------------------------ Report */

function reportParams(options: ReportOptions): Record<string, string> {
  const params: Record<string, string> = {
    minConfidence: String(options.minConfidence),
    includeEvidence: String(options.includeEvidence),
  }
  // Omit the parameter entirely when nothing is selected: the backend reads that as
  // "every system", which is the sensible default for an unfiltered report.
  if (options.systems.length > 0) {
    params.systems = options.systems.join(',')
  }
  return params
}

export async function getReport(options: ReportOptions): Promise<ReportResponse> {
  const { data } = await api.get<ReportResponse>('/report', { params: reportParams(options) })
  return data
}

/** Markdown is rendered server-side so the copy, the download and the API all agree. */
export async function getReportMarkdown(options: ReportOptions): Promise<string> {
  const { data } = await api.get<string>('/report/markdown', {
    params: { ...reportParams(options), download: 'false' },
    // Without this Axios sees Markdown tables and tries to parse them as JSON.
    responseType: 'text',
    transformResponse: [(value) => value],
  })
  return data
}

export default api
