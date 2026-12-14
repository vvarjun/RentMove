import { HttpClient } from '@angular/common/http';

/** Fetches a file with the signed-in user's token and hands it to the browser as a download. */
export function downloadFile(http: HttpClient, url: string, filename: string, onError: (message: string) => void) {
  http.get(url, { responseType: 'blob' }).subscribe({
    next: blob => {
      const link = document.createElement('a');
      link.href = URL.createObjectURL(blob); link.download = filename;
      document.body.appendChild(link); link.click(); link.remove();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
    },
    error: () => onError('Could not download ' + filename + '. Try again.')
  });
}
