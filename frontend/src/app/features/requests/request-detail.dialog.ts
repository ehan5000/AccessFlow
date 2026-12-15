import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { AccessRequest } from '../../core/models';
import { Avatar, LevelBadge, SensitivityBadge, StatusChip } from '../../shared/badges';
import { DurationPipe, LabelPipe } from '../../shared/format';
import { RequestAction } from './request-actions';

@Component({
  selector: 'af-request-detail',
  imports: [MatDialogModule, MatButtonModule, MatIconModule, DatePipe, StatusChip, LevelBadge, SensitivityBadge, Avatar, LabelPipe, DurationPipe],
  template: `
    <h2 mat-dialog-title class="dialog-title">
      {{ request.resource.name }}
      <af-status [status]="request.status" />
    </h2>
    <mat-dialog-content class="dialog-form">
      <div class="facts">
        <div>
          <span class="subtle">Requester</span>
          <span class="row">
            <af-avatar [name]="request.requester.fullName" [size]="24" />
            {{ request.requester.fullName }}
          </span>
          <span class="subtle">{{ request.requester.department }}</span>
        </div>
        <div>
          <span class="subtle">Access</span>
          <span class="row">
            <af-level [value]="request.permissionLevel" />
            <span>{{ request.durationDays | duration }}</span>
          </span>
        </div>
        <div>
          <span class="subtle">Resource</span>
          <span>{{ request.resource.type | label }}</span>
          <af-sensitivity [value]="request.resource.sensitivity" />
        </div>
        <div>
          <span class="subtle">Owner</span>
          <span>{{ request.resource.owner.fullName }}</span>
        </div>
      </div>

      <section>
        <h3>Justification</h3>
        <p class="quote">{{ request.justification }}</p>
      </section>

      <section>
        <h3>Timeline</h3>
        <ol class="timeline">
          <li>
            <span class="dot primary"></span>
            <div class="stack">
              <span>Submitted by {{ request.requester.fullName }}</span>
              <span class="subtle">{{ request.createdAt | date: 'medium' }}</span>
            </div>
          </li>
          @if (request.decidedAt) {
            <li>
              <span class="dot" [class]="request.status === 'APPROVED' ? 'success' : request.status === 'REJECTED' ? 'danger' : 'neutral'"></span>
              <div class="stack">
                <span>
                  {{ request.status | label }}
                  @if (request.reviewer) {
                    by {{ request.reviewer.fullName }}
                  }
                </span>
                <span class="subtle">{{ request.decidedAt | date: 'medium' }}</span>
                @if (request.reviewComment) {
                  <p class="quote">{{ request.reviewComment }}</p>
                }
              </div>
            </li>
          }
        </ol>
      </section>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      @if (request.allowedActions.cancel) {
        <button mat-button (click)="close('cancel')">Cancel request</button>
      }
      <span class="spacer"></span>
      <button mat-button mat-dialog-close>Close</button>
      @if (request.allowedActions.reject) {
        <button mat-stroked-button (click)="close('reject')">Reject</button>
      }
      @if (request.allowedActions.approve) {
        <button mat-flat-button (click)="close('approve')">Approve</button>
      }
    </mat-dialog-actions>
  `,
  styles: `
    .facts {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 16px;
      padding: 14px;
      background: var(--af-surface-muted);
      border: 1px solid var(--af-border);
      border-radius: var(--af-radius-sm);
      > div {
        display: flex;
        flex-direction: column;
        align-items: flex-start;
        gap: 4px;
      }
    }
    h3 {
      font-size: 13px;
      font-weight: 600;
      margin-bottom: 6px;
    }
    .quote {
      margin: 4px 0 0;
      padding: 10px 12px;
      border-left: 3px solid var(--af-border-strong);
      background: var(--af-surface-muted);
      border-radius: 4px;
      white-space: pre-wrap;
    }
    .timeline {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: 12px;
      li {
        display: flex;
        gap: 12px;
      }
    }
    .dot {
      width: 10px;
      height: 10px;
      margin-top: 6px;
      border-radius: 50%;
      flex-shrink: 0;
      background: var(--af-neutral);
      &.primary { background: var(--af-primary); }
      &.success { background: var(--af-success); }
      &.danger { background: var(--af-danger); }
    }
    .spacer {
      flex: 1;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RequestDetailDialog {
  protected readonly request = inject<AccessRequest>(MAT_DIALOG_DATA);
  private readonly ref = inject<MatDialogRef<RequestDetailDialog, RequestAction>>(MatDialogRef);

  protected close(action: RequestAction): void {
    this.ref.close(action);
  }
}
