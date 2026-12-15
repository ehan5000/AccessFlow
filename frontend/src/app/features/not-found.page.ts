import { ChangeDetectionStrategy, Component } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { EmptyState } from '../shared/layout-parts';

@Component({
  selector: 'af-not-found',
  imports: [EmptyState, MatButtonModule, RouterLink],
  template: `
    <div class="page">
      <div class="card">
        <af-empty-state icon="search" heading="Page not found" message="The page you were looking for does not exist.">
          <a mat-flat-button routerLink="/dashboard">Back to dashboard</a>
        </af-empty-state>
      </div>
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotFoundPage {}
