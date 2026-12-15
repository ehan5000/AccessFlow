import { BreakpointObserver } from '@angular/cdk/layout';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatTooltipModule } from '@angular/material/tooltip';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map, startWith, switchMap, catchError, of } from 'rxjs';
import { AccessRequestsApi } from '../core/api/access.api';
import { AuthService } from '../core/auth/auth.service';
import { Role } from '../core/models';
import { Avatar } from '../shared/badges';
import { LabelPipe } from '../shared/format';

interface NavItem {
  label: string;
  icon: string;
  link: string;
  role: Role;
  badge?: 'pendingReviews';
}

interface NavSection {
  title: string;
  items: NavItem[];
}

const NAVIGATION: NavSection[] = [
  {
    title: 'Overview',
    items: [{ label: 'Dashboard', icon: 'dashboard', link: '/dashboard', role: 'EMPLOYEE' }],
  },
  {
    title: 'Access',
    items: [
      { label: 'Resource catalog', icon: 'apps', link: '/catalog', role: 'EMPLOYEE' },
      { label: 'My requests', icon: 'send', link: '/requests', role: 'EMPLOYEE' },
      { label: 'My access', icon: 'key', link: '/access', role: 'EMPLOYEE' },
    ],
  },
  {
    title: 'Review',
    items: [
      { label: 'Approvals', icon: 'fact_check', link: '/approvals', role: 'APPROVER', badge: 'pendingReviews' },
      { label: 'Access grants', icon: 'shield_person', link: '/grants', role: 'APPROVER' },
    ],
  },
  {
    title: 'Administration',
    items: [
      { label: 'Resources', icon: 'inventory_2', link: '/admin/resources', role: 'ADMIN' },
      { label: 'Users', icon: 'group', link: '/admin/users', role: 'ADMIN' },
      { label: 'Audit log', icon: 'receipt_long', link: '/audit', role: 'ADMIN' },
    ],
  },
];

@Component({
  selector: 'af-shell',
  imports: [
    MatSidenavModule,
    MatIconModule,
    MatButtonModule,
    MatMenuModule,
    MatDividerModule,
    MatTooltipModule,
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    Avatar,
    LabelPipe,
  ],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Shell {
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly requestsApi = inject(AccessRequestsApi);

  protected readonly compact = toSignal(
    inject(BreakpointObserver)
      .observe('(max-width: 960px)')
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );
  protected readonly menuOpen = signal(false);

  protected readonly sections = computed(() =>
    NAVIGATION.map((section) => ({
      ...section,
      items: section.items.filter((item) => this.auth.hasRole(item.role)),
    })).filter((section) => section.items.length > 0),
  );

  /** Pending reviews for the sidebar badge, refreshed on every navigation. */
  protected readonly pendingReviews = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      startWith(null),
      filter(() => this.auth.hasRole('APPROVER')),
      switchMap(() =>
        this.requestsApi.search({ scope: 'REVIEW', status: 'PENDING' }, { page: 0, size: 1 }).pipe(
          map((page) => page.totalElements),
          catchError(() => of(0)),
        ),
      ),
    ),
    { initialValue: 0 },
  );

  protected navigated(): void {
    if (this.compact()) {
      this.menuOpen.set(false);
    }
  }
}
