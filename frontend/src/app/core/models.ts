// Shared API models. These mirror the backend DTOs (see the OpenAPI document at /v3/api-docs).

export type Role = 'EMPLOYEE' | 'APPROVER' | 'ADMIN';
export type PermissionLevel = 'READ' | 'WRITE' | 'ADMIN';
export type ResourceType = 'APPLICATION' | 'DATABASE' | 'REPOSITORY' | 'ENVIRONMENT' | 'INTERNAL_SERVICE';
export type Sensitivity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type RequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED';
export type GrantStatus = 'ACTIVE' | 'REVOKED' | 'EXPIRED' | 'SUPERSEDED';
export type AuditOutcome = 'SUCCESS' | 'FAILURE';
export type AuditCategory =
  | 'AUTHENTICATION'
  | 'SECURITY'
  | 'USER_ADMINISTRATION'
  | 'RESOURCE'
  | 'ACCESS_REQUEST'
  | 'PERMISSION';
export type DashboardScope = 'ORGANIZATION' | 'OWNED_RESOURCES' | 'PERSONAL';

export const ROLES: readonly Role[] = ['EMPLOYEE', 'APPROVER', 'ADMIN'];
export const PERMISSION_LEVELS: readonly PermissionLevel[] = ['READ', 'WRITE', 'ADMIN'];
export const RESOURCE_TYPES: readonly ResourceType[] = [
  'APPLICATION',
  'DATABASE',
  'REPOSITORY',
  'ENVIRONMENT',
  'INTERNAL_SERVICE',
];
export const SENSITIVITIES: readonly Sensitivity[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
export const REQUEST_STATUSES: readonly RequestStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'];
export const GRANT_STATUSES: readonly GrantStatus[] = ['ACTIVE', 'REVOKED', 'EXPIRED', 'SUPERSEDED'];
export const AUDIT_CATEGORIES: readonly AuditCategory[] = [
  'AUTHENTICATION',
  'SECURITY',
  'USER_ADMINISTRATION',
  'RESOURCE',
  'ACCESS_REQUEST',
  'PERMISSION',
];

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface User {
  id: string;
  email: string;
  fullName: string;
  role: Role;
  department: string;
  jobTitle: string | null;
  enabled: boolean;
  locked: boolean;
  lastLoginAt: string | null;
  createdAt: string;
  version: number;
}

export interface UserRef {
  id: string;
  fullName: string;
  email: string;
  department: string;
}

export interface TokenResponse {
  accessToken: string;
  tokenType: string;
  expiresAt: string;
  expiresIn: number;
  user: User;
}

export interface Resource {
  id: string;
  name: string;
  type: ResourceType;
  description: string;
  sensitivity: Sensitivity;
  owner: { id: string; fullName: string; email: string };
  maxGrantDays: number | null;
  archived: boolean;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface ResourceRef {
  id: string;
  name: string;
  type: ResourceType;
  sensitivity: Sensitivity;
  maxGrantDays: number | null;
  owner: UserRef;
}

export interface CatalogItem {
  resource: Resource;
  myGrant: { id: string; permissionLevel: PermissionLevel; expiresAt: string | null } | null;
  myPendingRequest: { id: string; permissionLevel: PermissionLevel; createdAt: string } | null;
}

export interface AccessRequest {
  id: string;
  requester: UserRef;
  resource: ResourceRef;
  permissionLevel: PermissionLevel;
  justification: string;
  durationDays: number | null;
  status: RequestStatus;
  reviewer: UserRef | null;
  reviewComment: string | null;
  decidedAt: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
  allowedActions: { approve: boolean; reject: boolean; cancel: boolean };
}

export interface Grant {
  id: string;
  user: UserRef;
  resource: ResourceRef;
  permissionLevel: PermissionLevel;
  status: GrantStatus;
  sourceRequestId: string | null;
  grantedBy: UserRef;
  grantedAt: string;
  expiresAt: string | null;
  expiringSoon: boolean;
  endedAt: string | null;
  endedBy: UserRef | null;
  endReason: string | null;
  version: number;
}

export interface AuditEvent {
  id: number;
  occurredAt: string;
  actorId: string | null;
  actorEmail: string;
  action: string;
  category: AuditCategory;
  outcome: AuditOutcome;
  entityType: string | null;
  entityId: string | null;
  resourceId: string | null;
  summary: string;
  beforeState: string | null;
  afterState: string | null;
  ipAddress: string | null;
  requestId: string | null;
}

export interface DashboardSummary {
  scope: DashboardScope;
  activeGrants: number;
  pendingRequests: number;
  expiringSoon: number;
  resources: number;
  approvedLast30Days: number;
  rejectedLast30Days: number;
  approvalRate: number | null;
  medianDecisionHours: number | null;
}

export interface TrendPoint {
  date: string;
  submitted: number;
  approved: number;
  rejected: number;
}

export interface Trends {
  scope: DashboardScope;
  days: number;
  points: TrendPoint[];
}

export interface Utilization {
  scope: DashboardScope;
  topResources: {
    resourceId: string;
    name: string;
    type: ResourceType;
    sensitivity: Sensitivity;
    activeGrants: number;
    pendingRequests: number;
  }[];
  byType: { type: ResourceType; activeGrants: number }[];
}

export interface ActivityItem {
  id: number;
  occurredAt: string;
  actorEmail: string;
  action: string;
  category: AuditCategory;
  outcome: AuditOutcome;
  summary: string;
}
