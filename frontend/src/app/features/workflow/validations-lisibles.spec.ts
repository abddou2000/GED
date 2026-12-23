import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { API_BASE } from '../../core/api';
import { AuthService } from '../../core/auth.service';
import { GED_ICONS } from '../../core/ged-icons';
import { MesWorkflow } from '../signature/mes-workflow/mes-workflow';
import { CircuitDocument } from './circuit-document/circuit-document';
import { WorkflowList } from './workflow-list/workflow-list';

/** Écrans de validation : dates au format français, rôles par leur libellé (« Direction Générale »). */
describe('Validations : dates et rôles lisibles', () => {
  let serveur: HttpTestingController;
  const LE = '2026-12-05T10:30:00';   // sans fuseau : l'heure du poste

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    TestBed.inject(AuthService).utilisateur.set({
      id: 'u', identifiant: 'admin', employeId: 'e', fullName: 'Admin', email: null, direction: null,
      roles: ['ADMINISTRATEUR'], permissions: ['GERER_REFERENTIELS'],
    });
    serveur = TestBed.inject(HttpTestingController);
  });

  /** Sert les réponses connues, une liste vide pour le reste. */
  function servir(f: ComponentFixture<unknown>, reponses: Record<string, unknown>): string {
    for (let tour = 0; tour < 3; tour++) {
      f.detectChanges();
      for (const r of serveur.match(() => true)) r.flush((reponses[r.request.url.slice(API_BASE.length)] ?? []) as object);
    }
    f.detectChanges();
    return (f.nativeElement as HTMLElement).textContent ?? '';
  }

  it('cartouche « Validation » de la fiche', () => {
    const f = TestBed.createComponent(CircuitDocument);
    f.componentRef.setInput('documentId', 'd1');
    const texte = servir(f, { '/workflow/documents/d1/circuits': [{
      id: 'c1', documentId: 'd1', document: 'Courrier', statut: 'ANNULE', regle: 'Visa', ouvertLe: LE, annuleLe: LE,
      annulePar: 'Sara', motifAnnulation: 'erreur', versionCouranteNumero: 1, peutDecider: false, peutAnnuler: false,
      validateurs: [{ id: 'v1', type: 'ROLE', roleCode: 'DIRECTION_GENERALE', roleLibelle: 'Direction Générale', libelle: 'Visa DG', etat: 'EN_ATTENTE' }],
      decisions: [{ id: 'x', validateurId: 'v1', versionNumero: 1, decision: 'VALIDE', motif: null, auteur: 'Omar', le: LE, caduque: false }],
    }] });
    expect(texte).toContain('ouvert le 05/12/2026');
    expect(texte).toContain('Annulé le 05/12/2026');
    expect(texte).toContain('05/12/2026 10:30');
    expect(texte).toContain('rôle Direction Générale');
    expect(texte).not.toMatch(/2026-12-05|DIRECTION_GENERALE/);
  });

  it('« Mes validations » : à traiter, historique, validateurs défaillants', () => {
    const f = TestBed.createComponent(MesWorkflow);
    const ligne = { circuitId: 'c1', documentId: 'd1', document: 'Courrier', libelle: 'Visa', versionNumero: 1 };
    const reponses = {
      '/workflow/a-traiter': { content: [{ ...ligne, validateurId: 'v1', type: 'NOMME', ouvertLe: LE, initiateur: 'Omar' }], total: 1 },
      '/workflow/historique': [{ ...ligne, id: 'x', decision: 'VALIDE', motif: null, le: LE, statutCircuit: 'VALIDE' }],
      '/workflow/anomalies': [{ ...ligne, validateurId: 'v2', employeId: null, employe: null, roleCode: 'DIRECTION_GENERALE',
        roleLibelle: 'Direction Générale', anomalie: 'AUCUN_PORTEUR', depuis: LE }],
      '/auth/me': { id: 'u', identifiant: 'admin', employeId: 'e', fullName: 'Admin', roles: ['ADMINISTRATEUR'], permissions: ['GERER_REFERENTIELS'] },
    };
    let texte = servir(f, reponses);
    for (const vue of ['pending', 'history', 'anomalies'] as const) {
      f.componentInstance.setView(vue);
      texte = servir(f, reponses);
      expect(texte, vue).toContain('05/12/2026');
      expect(texte, vue).not.toContain('2026-12-05');
    }
    expect(texte).toContain('rôle Direction Générale');
    expect(texte).not.toContain('DIRECTION_GENERALE');
  });

  it('« Règles de Workflow » : le validateur par rôle', () => {
    const texte = servir(TestBed.createComponent(WorkflowList), { '/workflow/regles': { content: [{ id: 'r1', name: 'Visa', workspaces: [],
      steps: [{ employeId: null, roleId: 'g', roleCode: 'DIRECTION_GENERALE', roleLibelle: 'Direction Générale', label: 'Visa DG', stepOrder: 1 }] }],
      total: 1, page: 0, size: 10, totalPages: 1 } });
    expect(texte).toContain('rôle Direction Générale');
    expect(texte).not.toContain('DIRECTION_GENERALE');
  });
});
