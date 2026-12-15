import { Injectable, inject } from '@angular/core';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { ICON_PATHS } from './icon-set';

/** Registers the bundled Material Symbols paths as named SVG icons (<mat-icon svgIcon="key">). */
@Injectable({ providedIn: 'root' })
export class AppIcons {
  private readonly registry = inject(MatIconRegistry);
  private readonly sanitizer = inject(DomSanitizer);

  register(): void {
    for (const [name, path] of Object.entries(ICON_PATHS)) {
      // Static, build-time constants from the icon package: never user-controlled content.
      const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -960 960 960" fill="currentColor"><path d="${path}"/></svg>`;
      this.registry.addSvgIconLiteral(name, this.sanitizer.bypassSecurityTrustHtml(svg));
    }
  }
}
