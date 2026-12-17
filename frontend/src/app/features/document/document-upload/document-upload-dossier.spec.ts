import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { MatAutocompleteTrigger } from '@angular/material/autocomplete';
import { MatIconRegistry } from '@angular/material/icon';
import { By, DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { Subject } from 'rxjs';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { DossierDepot, SelectOption } from '../../type-document/type-document.model';
import { DocumentUpload, filtrerDossiers } from './document-upload';

/**
 * Évolution du 14/12/2026 (demande 1) et ANO-F-016 : au dépôt, choix du
 * « Dossier de rangement » parmi les dossiers du périmètre du type où l'on peut
 * déposer ; dossier obligatoire pour un type valable pour tous les dossiers.
 */
describe('DocumentUpload — dossier de rangement', () => {
  let serveur: HttpTestingController;

  const MARCHES: DossierDepot[] = [
    { id: 'n0', name: 'Marchés', dossierDuType: true },
    { id: 'n1', name: 'Marchés › 2025 › Marché 12-2025', dossierDuType: false },
    { id: 'n2', name: 'Marchés › 2025 › Marché 15-2025', dossierDuType: false },
  ];

  function configurer(data: unknown): void {
    const ref = {
      disableClose: false,
      backdropClick: () => new Subject<MouseEvent>(),
      keydownEvents: () => new Subject<KeyboardEvent>(),
      close: () => undefined,
    };
    TestBed.configureTestingModule({
      imports: [DocumentUpload],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNativeDateAdapter(), provideNoopAnimations(),
        { provide: MatDialogRef, useValue: ref },
        ...(data ? [{ provide: MAT_DIALOG_DATA, useValue: data }] : []),
      ],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  }

  /** Ouvre le formulaire et répond aux lectures de l'ouverture : types, étiquettes, index. */
  function ouvrir(types: SelectOption[]): ComponentFixture<DocumentUpload> {
    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    for (const r of serveur.match(() => true)) {
      if (r.request.url.endsWith('/for-select')) r.flush(types);
      else r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    }
    f.detectChanges();
    return f;
  }

  /** Choisit le type et répond à la liste de ses dossiers. */
  function choisirType(f: ComponentFixture<DocumentUpload>, id: string, dossiers: DossierDepot[] | null): void {
    f.componentInstance.form.patchValue({ typeDocumentId: id });
    const r = serveur.expectOne(`${API_BASE}/type-documents/${id}/dossiers-depot`);
    if (dossiers) r.flush(dossiers); else r.flush(null, { status: 404, statusText: 'Introuvable' });
    // L'aperçu et le plan du type sont hors sujet ici.
    for (const autre of serveur.match(x => x.method === 'GET')) autre.flush(null, { status: 404, statusText: 'Introuvable' });
    f.detectChanges();
  }

  function joindre(f: ComponentFixture<DocumentUpload>): void {
    f.componentInstance.onFile({ target: { files: [new File(['x'], 'piece.pdf', { type: 'application/pdf' })] } } as unknown as Event);
  }

  function deposer(f: ComponentFixture<DocumentUpload>): FormData {
    f.componentInstance.submit();
    const depot = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/documents`);
    const corps = depot.request.body as FormData;
    depot.flush({ id: 'd9', statutIndexation: 'SANS_PLAN' });
    return corps;
  }

  it('sans type choisi : pas encore de champ Dossier', () => {
    configurer(null);
    const f = ouvrir([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
    expect(f.nativeElement.querySelector('input.dossier-cible')).toBeNull();
  });

  it('type rattaché à un dossier : ses sous-dossiers proposés, le dossier du type par défaut', () => {
    configurer(null);
    const f = ouvrir([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
    choisirType(f, 't1', MARCHES);
    expect(f.nativeElement.querySelector('input.dossier-cible')).toBeTruthy();
    expect(f.componentInstance.dossiersDepot().map(d => d.id)).toEqual(['n0', 'n1', 'n2']);
    expect(f.componentInstance.form.value.noeudId).toBe('n0');

    f.componentInstance.form.patchValue({ noeudId: 'n1' });
    joindre(f);
    expect(deposer(f).get('noeudId')).toBe('n1');
  });

  it("depuis un dossier : types filtrés pour ce dossier, et ce dossier choisi", () => {
    configurer({ dossierId: 'n2' });
    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    serveur.expectOne(r => r.url.endsWith('/type-documents/for-select') && r.params.get('dossierId') === 'n2')
      .flush([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
    for (const r of serveur.match(() => true)) r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    f.detectChanges();

    choisirType(f, 't1', MARCHES);
    expect(f.componentInstance.form.value.noeudId).toBe('n2');
    joindre(f);
    expect(deposer(f).get('noeudId')).toBe('n2');
  });

  it('type valable pour tous les dossiers : le dossier est obligatoire', () => {
    configurer(null);
    const f = ouvrir([{ id: 'tg', name: 'Facture', dossierId: null, dossier: null }]);
    choisirType(f, 'tg', MARCHES.slice(1));
    const c = f.componentInstance;
    expect(c.form.value.noeudId).toBeNull();
    joindre(f);
    c.submit();
    serveur.expectNone(r => r.method === 'POST' && r.url === `${API_BASE}/documents`);
    expect(c.form.get('noeudId')!.invalid).toBe(true);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Choisissez dans la liste le dossier où ranger le document');

    c.form.patchValue({ noeudId: 'n2' });
    expect(deposer(f).get('noeudId')).toBe('n2');
  });

  it('droits sur des sous-dossiers seulement : le choix du dossier est exigé', () => {
    configurer(null);
    const f = ouvrir([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
    choisirType(f, 't1', MARCHES.slice(1));
    const c = f.componentInstance;
    expect(c.form.value.noeudId).toBeNull();
    joindre(f);
    c.submit();
    serveur.expectNone(r => r.method === 'POST' && r.url === `${API_BASE}/documents`);
    c.form.patchValue({ noeudId: 'n1' });
    expect(deposer(f).get('noeudId')).toBe('n1');
  });

  it('un seul dossier possible : choisi d’office', () => {
    configurer(null);
    const f = ouvrir([{ id: 'tg', name: 'Facture', dossierId: null, dossier: null }]);
    choisirType(f, 'tg', [MARCHES[1]]);
    expect(f.componentInstance.form.value.noeudId).toBe('n1');
  });

  it("serveur antérieur (sans dossierId) : comportement d'avant, aucun emplacement imposé", () => {
    configurer(null);
    const f = ouvrir([{ id: 't1', name: 'Courrier' }]);
    choisirType(f, 't1', null);
    joindre(f);
    expect(deposer(f).get('noeudId')).toBeNull();
  });
  /* Remarque MMED du 16/12/2026 : avec des dizaines de marchés, le dossier se
     cherche en tapant une partie de son chemin. */
  describe('recherche du dossier', () => {
    const NOMBREUX: DossierDepot[] = [
      { id: 'n0', name: 'Marchés', dossierDuType: true },
      { id: 'a', name: 'Marchés › 2024 › Marché 03-2024', dossierDuType: false },
      { id: 'b', name: 'Marchés › 2025 › Marché 12-2025', dossierDuType: false },
      { id: 'c', name: 'Marchés › 2025 › Marché 15-2025', dossierDuType: false },
      { id: 'd', name: 'Marchés › 2026 › Marché 12-2026', dossierDuType: false },
    ];

    it('filtre sans accents ni majuscules, mots dans n’importe quel ordre', () => {
      expect(filtrerDossiers(NOMBREUX, '').length).toBe(5);
      expect(filtrerDossiers(NOMBREUX, '12-2025').map(d => d.id)).toEqual(['b']);
      expect(filtrerDossiers(NOMBREUX, '2025 marche 12').map(d => d.id)).toEqual(['b']);
      expect(filtrerDossiers(NOMBREUX, 'MARCHÉ 12').map(d => d.id)).toEqual(['b', 'd']);
      expect(filtrerDossiers(NOMBREUX, '  2025  ').map(d => d.id)).toEqual(['b', 'c']);
      expect(filtrerDossiers(NOMBREUX, '99-1999')).toEqual([]);
    });

    function taper(f: ComponentFixture<DocumentUpload>, texte: string): HTMLInputElement {
      const zone = f.nativeElement.querySelector('input.dossier-cible') as HTMLInputElement;
      zone.focus();
      zone.dispatchEvent(new Event('focusin'));
      zone.value = texte;
      zone.dispatchEvent(new Event('input'));
      f.detectChanges();
      return zone;
    }

    const options = () => Array.from(document.querySelectorAll('mat-option')) as HTMLElement[];

    it('taper une partie du chemin ne garde que les dossiers qui correspondent ; un clic choisit le dossier', async () => {
      configurer(null);
      const f = ouvrir([{ id: 'tg', name: 'Facture', dossierId: null, dossier: null }]);
      choisirType(f, 'tg', NOMBREUX.slice(1));
      await f.whenStable();
      const c = f.componentInstance;
      expect(c.form.value.noeudId).toBeNull();

      const zone = taper(f, '12-2025');
      expect(options().map(o => o.textContent!.trim())).toEqual(['Marchés › 2025 › Marché 12-2025']);
      // Taper seul ne choisit rien.
      expect(c.form.value.noeudId).toBeNull();

      options()[0].click();
      f.detectChanges();
      await f.whenStable();
      expect(c.form.value.noeudId).toBe('b');
      expect(zone.value).toBe('Marchés › 2025 › Marché 12-2025');
      joindre(f);
      expect(deposer(f).get('noeudId')).toBe('b');
    });

    it('aucun dossier ne correspond : message, et le dossier déjà choisi est gardé', async () => {
      configurer(null);
      const f = ouvrir([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
      choisirType(f, 't1', NOMBREUX);
      await f.whenStable();
      const c = f.componentInstance;
      expect(c.form.value.noeudId).toBe('n0');
      const zone = f.nativeElement.querySelector('input.dossier-cible') as HTMLInputElement;
      expect(zone.value).toBe('Marchés');

      taper(f, '99-1999');
      expect(options().map(o => o.textContent!.trim())).toEqual(['Aucun dossier ne contient « 99-1999 »']);
      expect(c.form.value.noeudId).toBe('n0');

      // La liste se referme sans choix (Échap, Tab, clic ailleurs) : la zone revient au dossier choisi.
      f.debugElement.query(By.directive(MatAutocompleteTrigger)).injector.get(MatAutocompleteTrigger).closePanel();
      f.detectChanges();
      await f.whenStable();
      expect(zone.value).toBe('Marchés');
      expect(c.form.value.noeudId).toBe('n0');
    });

    it('un dossier fixé par ailleurs (« Déposer ici ») s’affiche dans la zone', async () => {
      configurer({ dossierId: 'c' });
      const f = TestBed.createComponent(DocumentUpload);
      f.detectChanges();
      serveur.expectOne(r => r.url.endsWith('/type-documents/for-select'))
        .flush([{ id: 't1', name: 'Décompte', dossierId: 'n0', dossier: 'Marchés' }]);
      for (const r of serveur.match(() => true)) r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
      f.detectChanges();
      choisirType(f, 't1', NOMBREUX);
      await f.whenStable();
      const zone = f.nativeElement.querySelector('input.dossier-cible') as HTMLInputElement;
      expect(zone.value).toBe('Marchés › 2025 › Marché 15-2025');

      f.componentInstance.form.patchValue({ noeudId: 'a' });
      f.detectChanges();
      await f.whenStable();
      expect(zone.value).toBe('Marchés › 2024 › Marché 03-2024');
    });
  });
});
