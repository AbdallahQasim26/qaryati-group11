/**
 * Shared configuration, test data, and helper utilities for Qaryati k6 load tests.
 * 
 * @author AliFoq
 */

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';

export const SEARCH_TERMS = [
    'دير', 'عين', 'بيت', 'كفر', 'مجدل', 'صفا', 'طيرة', 'جنين', 'نابلس', 'يافا',
    'حيفا', 'عكا', 'القدس', 'طولكرم', 'قلقيلية', 'رام الله', 'الخليل', 'بئر السبع',
    'غزة', 'بيسان', 'طبريا', 'صفد', 'الناصرة', 'سلفيت', 'أريحا', 'بيت لحم'
];

export const GOVERNORATES = [
    'القدس', 'رام الله والبيرة', 'نابلس', 'الخليل', 'جنين', 'طولكرم',
    'قلقيلية', 'سلفيت', 'بيت لحم', 'أريحا والأغوار', 'طوباس والأغوار الشمالية'
];

export const VILLAGE_IDS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20];

export function randomItem(array) {
    return array[Math.floor(Math.random() * array.length)];
}

export function randomInt(min, max) {
    return Math.floor(Math.random() * (max - min + 1)) + min;
}

export function randomString(length = 8) {
    const chars = 'abcdefghijklmnopqrstuvwxyz0123456789';
    let result = '';
    for (let i = 0; i < length; i++) {
        result += chars.charAt(Math.floor(Math.random() * chars.length));
    }
    return result;
}

export const JSON_HEADERS = {
    'Content-Type': 'application/json',
    'Accept': 'application/json'
};
