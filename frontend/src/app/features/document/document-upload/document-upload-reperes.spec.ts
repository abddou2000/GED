import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { Subject } from 'rxjs';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { Apercu } from '../../indexation/indexation.model';
import { SelectOption } from '../../type-document/type-document.model';
import { DocumentUpload } from './document-upload';

/**
 * Évolution MMED du 14/12/2026 (demande 2) : au dépôt, chaque valeur dit d'où
 * elle vient — « document · p. N » si elle a été lue après un repère, « nom du
 * fichier », ou « à saisir » — et l'écran demande de relire ce que l'OCR a lu.
 */
describe('DocumentUpload — valeurs lues dans le document', () => {
  let serveur: HttpTestingController;

  const TYPES: SelectOption[] = [{ id: 't1', name: 'Décompte', plan: 'Fiche Décompte', formats: ['pdf'], tailleMaxMo: 20 }];

  const champ = (libelle: string, valeur: string | null, source: 'DOCUMENT' | 'NOM_FICHIER' | null, page?: number) => ({
    indexFieldId: libelle, code: libelle, libelle, fieldType: 'TEXTE' as const, options: [], valeurProposee: valeur,
    source, page: page ?? null, valeurActuelle: null, reconnue: valeur !== null, motif: valeur ? null : 'Repère introuvable',
  });

  function apercu(provenance: Apercu['provenanceTexte'], lecture: string | null): Apercu {
    return {
      planNom: 'Fiche Décompte', separateur: '_', nbReconnus: 2, nbAttendus: 3, nomPropose: null, avertissement: null,
      provenanceTexte: provenance, lectureDocument: lecture,
      champs: [
        champ('N° de marché', '12/2025', 'DOCUMENT', 1),
        champ('N° de décompte', '7', 'NOM_FICHIER'),
        champ('Montant', null, null),
      ],
    };
  }

  function ouvrir(reponse: Apercu): ComponentFixture<DocumentUpload> {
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
      ],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);

    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    for (const r of serveur.match(() => true)) {
      if (r.request.url.endsWith('/for-select')) r.flush(TYPES);
      else r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    }
    f.componentInstance.form.patchValue({ typeDocumentId: 't1' });
    for (const r of serveur.match(x => x.method === 'GET')) r.flush(null, { status: 404, statusText: 'Introuvable' });
    f.componentInstance.onFile({
      target: { files: [new File(['%PDF'], 'SCAN_20261201_0007.pdf', { type: 'application/pdf' })] },
    } as unknown as Event);
    serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/indexation/apercu`).flush(reponse);
    f.detectChanges();
    return f;
  }

  it('source de chaque valeur : document avec sa page, nom du fichier, ou à saisir', () => {
    const el = ouvrir(apercu('COUCHE_TEXTE', null)).nativeElement as HTMLElement;
    const sources = Array.from(el.querySelectorAll('.p-src')).map(s => s.textContent?.trim());
    expect(sources).toEqual(['document · p. 1', 'nom du fichier', 'à saisir']);
    expect(el.textContent).not.toContain('reconnaissance optique');
  });

  it('valeurs lues sur un scan : l’écran demande de les relire ; lecture limitée : il le dit', () => {
    const el = ouvrir(apercu('OCR', 'Lecture limitée aux 3 premières pages sur 12.')).nativeElement as HTMLElement;
    expect(el.textContent).toContain('reconnaissance optique');
    expect(el.textContent).toContain('Lecture limitée aux 3 premières pages sur 12.');
  });
  /* Étape 3 des remarques MMED du 16/12/2026 : un chiffre douteux d'un scan ne
     remplit pas le champ ; la lecture est montrée « à vérifier », à reprendre. */
  it('scan peu lisible : valeur non proposée, montrée « à vérifier », reprise d’un clic', () => {
    const reponse = apercu('OCR', null);
    reponse.champs[2] = {
      ...champ('Montant', null, null), fieldType: 'NOMBRE', valeurDouteuse: '967654.32',
      motif: 'Scan peu lisible : la valeur lue (p. 1) comporte un chiffre douteux.',
    };
    const f = ouvrir(reponse);
    const el = f.nativeElement as HTMLElement;
    const sources = Array.from(el.querySelectorAll('.p-src')).map(s => s.textContent?.trim());
    expect(sources).toEqual(['document · p. 1', 'nom du fichier', 'à vérifier']);
    const ligne = el.querySelector('.doute-ligne') as HTMLElement;
    expect(ligne.textContent).toContain('967\u202f654,32');
    expect((el.querySelectorAll('.prop')[2].querySelector('input') as HTMLInputElement).value).toBe('');

    (ligne.querySelector('button.reprendre') as HTMLButtonElement).click();
    f.detectChanges();
    expect(f.componentInstance['valeursIndex']()['Montant']).toBe('967654.32');
    expect(el.querySelector('.doute-ligne')).toBeNull();
  });
});
