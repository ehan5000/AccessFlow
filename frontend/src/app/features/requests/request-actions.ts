import { Injectable, inject } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { Observable, catchError, filter, of, switchMap } from 'rxjs';
import { AccessRequestsApi } from '../../core/api/access.api';
import { problemCode } from '../../core/http/problem';
import { AccessRequest } from '../../core/models';
import { Notifier } from '../../core/notifier.service';
import { ActionDialog, ActionDialogData, ActionDialogResult } from '../../shared/action-dialog';

export type RequestAction = 'approve' | 'reject' | 'cancel';

/**
 * Confirms and performs a decision on a request. Emits the updated request, or null when the
 * action failed; emits nothing if the person dismissed the dialog.
 */
@Injectable({ providedIn: 'root' })
export class RequestActions {
  private readonly dialog = inject(MatDialog);
  private readonly api = inject(AccessRequestsApi);
  private readonly notifier = inject(Notifier);

  perform(action: RequestAction, request: AccessRequest): Observable<AccessRequest | null> {
    const who = request.requester.fullName;
    const what = `${request.permissionLevel} access to ${request.resource.name}`;
    const dialogs: Record<RequestAction, ActionDialogData> = {
      approve: {
        title: 'Approve request',
        message: `${who} will receive ${what}${request.durationDays ? ` for ${request.durationDays} days` : ''}.`,
        confirmText: 'Approve',
        icon: 'check_circle',
        field: { label: 'Comment (optional)', maxLength: 1000 },
      },
      reject: {
        title: 'Reject request',
        message: `${who} asked for ${what}. Explain the decision so they know what to do next.`,
        confirmText: 'Reject',
        tone: 'danger',
        icon: 'block',
        field: { label: 'Reason', required: true, minLength: 5, maxLength: 1000 },
      },
      cancel: {
        title: 'Cancel request',
        message: `Withdraw your request for ${what}?`,
        confirmText: 'Cancel request',
        tone: 'danger',
        icon: 'cancel',
      },
    };

    return this.dialog
      .open<ActionDialog, ActionDialogData, ActionDialogResult>(ActionDialog, {
        data: dialogs[action],
        width: '480px',
      })
      .afterClosed()
      .pipe(
        filter((result): result is string => result !== undefined),
        switchMap((comment) => {
          const call =
            action === 'approve'
              ? this.api.approve(request, comment || null)
              : action === 'reject'
                ? this.api.reject(request, comment)
                : this.api.cancel(request);
          return call.pipe(
            catchError((err: unknown) => {
              this.notifier.error(
                problemCode(err) === 'CONCURRENT_MODIFICATION'
                  ? 'This request was changed by someone else. The list has been refreshed.'
                  : err,
              );
              return of(null);
            }),
          );
        }),
      )
      .pipe(
        switchMap((updated) => {
          if (updated) {
            const verb = { approve: 'approved', reject: 'rejected', cancel: 'cancelled' }[action];
            this.notifier.success(`Request ${verb}.`);
          }
          return of(updated);
        }),
      );
  }
}
