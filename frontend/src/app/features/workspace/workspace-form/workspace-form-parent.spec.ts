import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../../core/api';
import { WorkspaceForm } from './workspace-form';

/** Remarque MMED du 23/12/2026 : « Modifier » change aussi le dossier parent, choisi par son chemin complet. */
describe('WorkspaceForm — dossier parent', () => {
  it('liste les dossiers par leur chemin : deux dossiers « 2025 » se distinguent', async () => {
    TestBed.configureTestingModule({
      imports: [WorkspaceForm],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: { workspace: null, parentId: null } },
        { provide: MatDialogRef, useValue: { close: () => undefined } },
      ],
    });
    const serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(WorkspaceForm);
    f.detectChanges();
    serveur.expectOne(`${API_BASE}/workspaces/for-select`).flush([
      { id: 'a', name: '2025', chemin: "Appels d'offres › 2025" }, { id: 'm', name: '2025', chemin: 'Marchés › 2025' }]);
    for (const r of serveur.match(() => true)) r.flush([]);   // employés, modules
    f.detectChanges();
    const parent = f.nativeElement.querySelector('mat-select[formcontrolname=parentId]') as HTMLElement;
    (parent.querySelector('.mat-mdc-select-trigger') as HTMLElement).click();
    f.detectChanges();
    await f.whenStable();
    expect([...document.querySelectorAll('.cdk-overlay-container mat-option')].map(o => o.textContent?.trim()))
      .toEqual(['— Aucun (racine) —', "Appels d'offres › 2025", 'Marchés › 2025']);
  });
});
