/**
 * The small parts that several pages share, in one file of the build. Without this the build makes a file for each part, and a phone on a slow
 * connection waits for up to nine of them. Every page that is loaded on its own imports it. A part missing here only becomes a file again.
 */
import '../api/divisions';
import '../api/mine';
import '../api/problem';
import '../api/reports';
import '../pages/blocked-note';
import './area-map';
import './area-pick';
import './calls';
import './field';
import './locate';
import './logo';
import './my-area';
import './old-note';
import './said';
import './sending';
import './sign-in-form';
import './street-map';
import './times';
import './trouble';
import './waiting';
import './warning-list';
