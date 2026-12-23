import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { API_BASE } from '../../core/api';
import { PageResult, SelectOption, TreeNode, WorkSpace, WorkSpaceRequest } from './workspace.model';

@Injectable({ providedIn: 'root' })
export class WorkspaceService {
  private http = inject(HttpClient);
  private url = `${API_BASE}/workspaces`;

  /** Dossiers dépliés dans l'arbre, le temps de la session : ouvrir une fiche puis revenir ne replie rien. */
  readonly dossiersDeplies = signal<Set<string>>(new Set());

  list(page = 0, size = 10, search = '', sortBy = '', sortDir = 'desc'): Observable<PageResult<WorkSpace>> {
    return this.http.get<PageResult<WorkSpace>>(this.url, {
      params: { page, size, search, sortBy, sortDir },
    });
  }

  trashed(page = 0, size = 10, search = '', sortBy = '', sortDir = 'desc'): Observable<PageResult<WorkSpace>> {
    return this.http.get<PageResult<WorkSpace>>(`${this.url}/trashed`, {
      params: { page, size, search, sortBy, sortDir },
    });
  }

  tree(): Observable<TreeNode[]> {
    return this.http.get<TreeNode[]>(`${this.url}/tree`);
  }

  forSelect(): Observable<SelectOption[]> {
    return this.http.get<SelectOption[]>(`${this.url}/for-select`);
  }

  /** Code que recevrait un nouvel espace ou sous-dossier de ce nom (aperçu pendant la saisie ; gestion des espaces). */
  codePropose(nom: string, parentId: string | null): Observable<{ code: string }> {
    const params: Record<string, string> = parentId ? { nom, parentId } : { nom };
    return this.http.get<{ code: string }>(`${this.url}/code-propose`, { params });
  }

  get(id: string): Observable<WorkSpace> {
    return this.http.get<WorkSpace>(`${this.url}/${id}`);
  }

  create(body: WorkSpaceRequest): Observable<WorkSpace> {
    return this.http.post<WorkSpace>(this.url, body);
  }

  update(id: string, body: WorkSpaceRequest): Observable<WorkSpace> {
    return this.http.put<WorkSpace>(`${this.url}/${id}`, body);
  }

  delete(id: string): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`);
  }

  restore(id: string): Observable<void> {
    return this.http.patch<void>(`${this.url}/${id}/restore`, {});
  }

  move(id: string, parentId: string | null): Observable<WorkSpace> {
    return this.http.patch<WorkSpace>(`${this.url}/${id}/parent`, { parentId });
  }

  archive(id: string): Observable<WorkSpace> {
    return this.http.patch<WorkSpace>(`${this.url}/${id}/archive`, {});
  }

  multipleDelete(ids: string[]): Observable<void> {
    return this.http.delete<void>(`${this.url}/multiple-delete`, { body: { ids } });
  }

  multipleRestore(ids: string[]): Observable<void> {
    return this.http.patch<void>(`${this.url}/multiple-restore`, { ids });
  }

  /**
   * Crée un dossier dans un espace ou un dossier (POST /noeuds/{id}/dossiers,
   * Déposer sur le parent) : le formulaire simple des espaces d'échange
   * (D12, ANO-F-016), sans code, propriétaire ni statut.
   */
  creerDossier(parentId: string, corps: { nom: string; description?: string | null }): Observable<WorkSpace> {
    return this.http.post<WorkSpace>(`${API_BASE}/noeuds/${parentId}/dossiers`, corps);
  }
}
