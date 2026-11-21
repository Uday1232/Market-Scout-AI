import '@testing-library/jest-dom';
import * as matchers from 'vitest-axe/matchers';
import { expect } from 'vitest';

expect.extend(matchers);

// Mock HTMLCanvasElement.getContext to suppress jsdom canvas warning during axe accessibility checks
HTMLCanvasElement.prototype.getContext = () => null;

