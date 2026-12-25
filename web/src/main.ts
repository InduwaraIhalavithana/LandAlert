import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';

bootstrapApplication(App, appConfig).catch((err) => {
  console.error(err);
  // Not even the texts could be loaded, so this one is written here, in all three languages.
  const note = document.createElement('p');
  note.className = 'broken';
  note.setAttribute('role', 'alert');
  note.append(
    'මෙම වෙබ් අඩවිය පූරණය නොවීය. පිටුව නැවත පූරණය කරන්න. අනතුරකදී 117 අමතන්න.',
    document.createElement('br'),
    'தளம் ஏற்றப்படவில்லை. பக்கத்தை மீண்டும் ஏற்றுங்கள். ஆபத்தில் 117ஐ அழையுங்கள்.',
    document.createElement('br'),
    'The site did not load. Reload the page. In danger, call 117.',
  );
  document.body.replaceChildren(note);
});
