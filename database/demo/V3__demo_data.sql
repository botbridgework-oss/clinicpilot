-- =============================================================================
-- ClinicPilot V3: synthetic demo data for two clinics
--
-- DEMO ONLY. This file lives outside database/migrations and is applied only
-- when the `demo` Spring profile is active. Never enable that profile against
-- a production database.
--
-- Everything here is invented: clinics, staff, patients, addresses and
-- registration numbers. Phone numbers use +91 00000 0xxxx, which is not a
-- valid Indian mobile range, so no message can reach a real person.
-- Dates are relative to the day the migration runs, so the demo always has
-- a "yesterday", a "today" and a "tomorrow".
--
-- All demo staff log in with the password:  ClinicPilot-Demo-1
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;   -- bcrypt hashes for the demo password

-- Timestamp on a day relative to today, at a wall-clock time in India.
CREATE FUNCTION pg_temp.demo_ts(day_offset integer, t time) RETURNS timestamptz
    LANGUAGE sql AS
$$
    SELECT (CURRENT_DATE + day_offset + t) AT TIME ZONE 'Asia/Kolkata'
$$;

-- -----------------------------------------------------------------------------
-- Clinics
-- -----------------------------------------------------------------------------

INSERT INTO clinics (id, name, address_line1, address_line2, city, state, pincode, phone, email,
                     letterhead_tagline, prescription_footer, next_patient_no)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'Sunrise Family Clinic (Demo)',
     '12 Demo Lane', 'Sample Nagar', 'Pune', 'Maharashtra', '411001', '+910000000100',
     'frontdesk@sunrise-demo.example', 'General medicine for the whole family',
     'Demo prescription. Not valid for dispensing.', 7),
    ('b0000000-0000-4000-8000-000000000001', 'Lakeview Child Care Clinic (Demo)',
     '45 Example Road', 'Test Layout', 'Bengaluru', 'Karnataka', '560001', '+910000000200',
     'frontdesk@lakeview-demo.example', 'Paediatric care',
     'Demo prescription. Not valid for dispensing.', 5);

-- -----------------------------------------------------------------------------
-- Users
-- -----------------------------------------------------------------------------

INSERT INTO users (id, clinic_id, full_name, phone, email, password_hash, role, is_owner,
                   registration_no, qualification, specialization)
VALUES
    -- Sunrise: owner doctor, second doctor, receptionist
    ('a0000000-0001-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001',
     'Dr. Anita Deshmukh', '+910000000101', 'anita@sunrise-demo.example',
     crypt('ClinicPilot-Demo-1', gen_salt('bf', 10)), 'DOCTOR', true,
     'DEMO-MH-0001', 'MBBS, MD (Medicine)', 'General Physician'),
    ('a0000000-0001-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000001',
     'Dr. Rohan Phadke', '+910000000102', 'rohan@sunrise-demo.example',
     crypt('ClinicPilot-Demo-1', gen_salt('bf', 10)), 'DOCTOR', false,
     'DEMO-MH-0002', 'MBBS', 'General Physician'),
    ('a0000000-0001-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000001',
     'Meera Joshi', '+910000000103', 'meera@sunrise-demo.example',
     crypt('ClinicPilot-Demo-1', gen_salt('bf', 10)), 'RECEPTIONIST', false,
     NULL, NULL, NULL),
    -- Lakeview: owner doctor, receptionist
    ('b0000000-0001-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000001',
     'Dr. Kavya Rao', '+910000000201', 'kavya@lakeview-demo.example',
     crypt('ClinicPilot-Demo-1', gen_salt('bf', 10)), 'DOCTOR', true,
     'DEMO-KA-0001', 'MBBS, DCH', 'Paediatrician'),
    ('b0000000-0001-4000-8000-000000000002', 'b0000000-0000-4000-8000-000000000001',
     'Suresh Gowda', '+910000000202', 'suresh@lakeview-demo.example',
     crypt('ClinicPilot-Demo-1', gen_salt('bf', 10)), 'RECEPTIONIST', false,
     NULL, NULL, NULL);

-- -----------------------------------------------------------------------------
-- Doctor schedules
-- -----------------------------------------------------------------------------

-- Dr. Deshmukh: Monday to Saturday mornings, 15-minute slots
INSERT INTO doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
SELECT 'a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000001',
       d, '09:00', '13:00', 15
FROM generate_series(1, 6) AS d;

-- Dr. Phadke: Monday to Friday evenings, 15-minute slots
INSERT INTO doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
SELECT 'a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000002',
       d, '17:00', '20:00', 15
FROM generate_series(1, 5) AS d;

-- Dr. Rao: Monday to Saturday, 20-minute slots
INSERT INTO doctor_schedules (clinic_id, doctor_id, weekday, start_time, end_time, slot_minutes)
SELECT 'b0000000-0000-4000-8000-000000000001', 'b0000000-0001-4000-8000-000000000001',
       d, '10:00', '14:00', 20
FROM generate_series(1, 6) AS d;

-- -----------------------------------------------------------------------------
-- Patients
-- -----------------------------------------------------------------------------

INSERT INTO patients (id, clinic_id, patient_code, full_name, phone, date_of_birth, dob_estimated,
                      gender, address, city, pincode, blood_group, allergies, medical_notes,
                      whatsapp_opt_in, whatsapp_opt_in_at, created_by, created_at)
VALUES
    -- Sunrise Family Clinic
    ('a0000000-0002-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001',
     'P-000001', 'Ramesh Patil', '+910000000111', DATE '1978-04-12', false, 'MALE',
     '3 Sample Street', 'Pune', '411002', 'B+', NULL, 'Type 2 diabetes',
     true, pg_temp.demo_ts(-30, '10:00'), 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(-30, '10:00')),
    ('a0000000-0002-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000001',
     'P-000002', 'Sunita Patil', '+910000000111', DATE '1982-09-03', false, 'FEMALE',
     '3 Sample Street', 'Pune', '411002', 'O+', 'Penicillin', NULL,
     true, pg_temp.demo_ts(-30, '10:05'), 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(-30, '10:05')),
    ('a0000000-0002-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000001',
     'P-000003', 'Imran Shaikh', '+910000000113', DATE '1990-01-01', true, 'MALE',
     '18 Placeholder Chowk', 'Pune', '411003', NULL, NULL, NULL,
     false, NULL, 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(-12, '11:30')),
    ('a0000000-0002-4000-8000-000000000004', 'a0000000-0000-4000-8000-000000000001',
     'P-000004', 'Lata Kamble', '+910000000114', DATE '1956-11-20', false, 'FEMALE',
     '7 Fictional Colony', 'Pune', '411004', 'A+', NULL, 'Hypertension',
     true, pg_temp.demo_ts(-9, '09:40'), 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(-9, '09:40')),
    ('a0000000-0002-4000-8000-000000000005', 'a0000000-0000-4000-8000-000000000001',
     'P-000005', 'Neha Kulkarni', '+910000000115', DATE '1998-06-25', false, 'FEMALE',
     '22 Demo Heights', 'Pune', '411005', 'AB+', NULL, NULL,
     true, pg_temp.demo_ts(0, '08:50'), 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(0, '08:50')),
    ('a0000000-0002-4000-8000-000000000006', 'a0000000-0000-4000-8000-000000000001',
     'P-000006', 'Vikram Jadhav', '+910000000116', DATE '1971-01-01', true, 'MALE',
     NULL, 'Pune', NULL, NULL, 'Sulfa drugs', NULL,
     false, NULL, 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(0, '09:05')),
    -- Lakeview Child Care Clinic
    ('b0000000-0002-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000001',
     'P-000001', 'Aarav Hegde', '+910000000211', CURRENT_DATE - 1500, false, 'MALE',
     '9 Sample Cross', 'Bengaluru', '560002', 'O+', NULL, NULL,
     true, pg_temp.demo_ts(-20, '10:15'), 'b0000000-0001-4000-8000-000000000002',
     pg_temp.demo_ts(-20, '10:15')),
    ('b0000000-0002-4000-8000-000000000002', 'b0000000-0000-4000-8000-000000000001',
     'P-000002', 'Diya Shetty', '+910000000212', CURRENT_DATE - 800, false, 'FEMALE',
     '31 Example Main', 'Bengaluru', '560003', NULL, 'Egg', NULL,
     false, NULL, 'b0000000-0001-4000-8000-000000000002',
     pg_temp.demo_ts(-1, '10:40')),
    ('b0000000-0002-4000-8000-000000000003', 'b0000000-0000-4000-8000-000000000001',
     'P-000003', 'Kabir Nair', '+910000000213', CURRENT_DATE - 2600, false, 'MALE',
     '5 Test Block', 'Bengaluru', '560004', 'B-', NULL, 'Mild asthma',
     true, pg_temp.demo_ts(-15, '12:00'), 'b0000000-0001-4000-8000-000000000002',
     pg_temp.demo_ts(-15, '12:00')),
    ('b0000000-0002-4000-8000-000000000004', 'b0000000-0000-4000-8000-000000000001',
     'P-000004', 'Ananya Reddy', '+910000000214', CURRENT_DATE - 300, false, 'FEMALE',
     '14 Placeholder Road', 'Bengaluru', '560005', NULL, NULL, NULL,
     false, NULL, 'b0000000-0001-4000-8000-000000000002',
     pg_temp.demo_ts(0, '09:45'));

-- -----------------------------------------------------------------------------
-- Appointments
-- -----------------------------------------------------------------------------

INSERT INTO appointments (id, clinic_id, patient_id, doctor_id, appointment_date, slot_time, type,
                          status, token_number, reason, booked_by, checked_in_at, started_at,
                          completed_at, cancelled_at, cancel_reason)
VALUES
    -- Sunrise, yesterday
    ('a0000000-0003-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE - 1, '09:00', 'SCHEDULED', 'COMPLETED', 1, 'Diabetes review',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(-1, '08:55'),
     pg_temp.demo_ts(-1, '09:02'), pg_temp.demo_ts(-1, '09:14'), NULL, NULL),
    ('a0000000-0003-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000002', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE - 1, '09:15', 'SCHEDULED', 'COMPLETED', 2, 'Cold and sore throat',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(-1, '08:56'),
     pg_temp.demo_ts(-1, '09:16'), pg_temp.demo_ts(-1, '09:27'), NULL, NULL),
    ('a0000000-0003-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000003', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE - 1, NULL, 'WALK_IN', 'COMPLETED', 3, 'Acidity',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(-1, '09:40'),
     pg_temp.demo_ts(-1, '09:45'), pg_temp.demo_ts(-1, '09:55'), NULL, NULL),
    ('a0000000-0003-4000-8000-000000000004', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000004', 'a0000000-0001-4000-8000-000000000002',
     CURRENT_DATE - 1, '17:00', 'SCHEDULED', 'NO_SHOW', NULL, 'Blood pressure check',
     'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL, NULL, NULL),
    -- Sunrise, today: one of each queue state
    ('a0000000-0003-4000-8000-000000000005', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000005', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '09:00', 'SCHEDULED', 'COMPLETED', 1, 'Fever',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(0, '08:52'),
     pg_temp.demo_ts(0, '09:01'), pg_temp.demo_ts(0, '09:12'), NULL, NULL),
    ('a0000000-0003-4000-8000-000000000006', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000006', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '09:15', 'SCHEDULED', 'IN_CONSULTATION', 2, 'Knee pain',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(0, '09:06'),
     pg_temp.demo_ts(0, '09:15'), NULL, NULL, NULL),
    ('a0000000-0003-4000-8000-000000000007', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000002', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '09:30', 'SCHEDULED', 'CHECKED_IN', 3, 'Cold not improving',
     'a0000000-0001-4000-8000-000000000003', pg_temp.demo_ts(0, '09:20'),
     NULL, NULL, NULL, NULL),
    ('a0000000-0003-4000-8000-000000000008', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000003', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '10:00', 'SCHEDULED', 'BOOKED', NULL, 'Acidity follow-up',
     'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL, NULL, NULL),
    ('a0000000-0003-4000-8000-000000000009', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000004', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '10:15', 'SCHEDULED', 'CANCELLED', NULL, 'Blood pressure check',
     'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL,
     pg_temp.demo_ts(-1, '18:30'), 'Patient asked to move to tomorrow'),
    -- Sunrise, tomorrow
    ('a0000000-0003-4000-8000-000000000010', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000004', 'a0000000-0001-4000-8000-000000000001',
     CURRENT_DATE + 1, '09:00', 'SCHEDULED', 'BOOKED', NULL, 'Blood pressure check',
     'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL, NULL, NULL),
    ('a0000000-0003-4000-8000-000000000011', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000005', 'a0000000-0001-4000-8000-000000000002',
     CURRENT_DATE + 1, '17:00', 'SCHEDULED', 'BOOKED', NULL, 'Fever review',
     'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL, NULL, NULL),
    -- Lakeview, yesterday
    ('b0000000-0003-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000001', 'b0000000-0001-4000-8000-000000000001',
     CURRENT_DATE - 1, '10:00', 'SCHEDULED', 'COMPLETED', 1, 'Cough',
     'b0000000-0001-4000-8000-000000000002', pg_temp.demo_ts(-1, '09:55'),
     pg_temp.demo_ts(-1, '10:03'), pg_temp.demo_ts(-1, '10:18'), NULL, NULL),
    ('b0000000-0003-4000-8000-000000000002', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000002', 'b0000000-0001-4000-8000-000000000001',
     CURRENT_DATE - 1, NULL, 'WALK_IN', 'COMPLETED', 2, 'Loose motions',
     'b0000000-0001-4000-8000-000000000002', pg_temp.demo_ts(-1, '10:42'),
     pg_temp.demo_ts(-1, '10:50'), pg_temp.demo_ts(-1, '11:04'), NULL, NULL),
    -- Lakeview, today
    ('b0000000-0003-4000-8000-000000000003', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000003', 'b0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '10:00', 'SCHEDULED', 'CHECKED_IN', 1, 'Wheezing',
     'b0000000-0001-4000-8000-000000000002', pg_temp.demo_ts(0, '09:50'),
     NULL, NULL, NULL, NULL),
    ('b0000000-0003-4000-8000-000000000004', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000004', 'b0000000-0001-4000-8000-000000000001',
     CURRENT_DATE, '10:20', 'SCHEDULED', 'BOOKED', NULL, 'Vaccination advice',
     'b0000000-0001-4000-8000-000000000002', NULL, NULL, NULL, NULL, NULL),
    -- Lakeview, tomorrow
    ('b0000000-0003-4000-8000-000000000005', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000001', 'b0000000-0001-4000-8000-000000000001',
     CURRENT_DATE + 1, '10:00', 'SCHEDULED', 'BOOKED', NULL, 'Cough review',
     'b0000000-0001-4000-8000-000000000002', NULL, NULL, NULL, NULL, NULL);

-- -----------------------------------------------------------------------------
-- Prescriptions: inserted as drafts, given their items, then finalised. Items
-- cannot be added once a prescription is finalised.
-- -----------------------------------------------------------------------------

INSERT INTO prescriptions (id, clinic_id, appointment_id, patient_id, doctor_id, vitals,
                           complaints, diagnosis, advice, follow_up_date, created_at)
VALUES
    ('a0000000-0004-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000001',
     'a0000000-0001-4000-8000-000000000001',
     '{"bp": "132/84", "pulse": 78, "weightKg": 81.0, "fastingSugarMgDl": 142}',
     'Routine review, no new complaints', 'Type 2 diabetes mellitus',
     'Walk 30 minutes daily. Repeat fasting sugar before next visit.',
     CURRENT_DATE + 6, pg_temp.demo_ts(-1, '09:04')),
    ('a0000000-0004-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000002', 'a0000000-0002-4000-8000-000000000002',
     'a0000000-0001-4000-8000-000000000001',
     '{"bp": "118/76", "pulse": 82, "tempF": 99.1}',
     'Sore throat and runny nose for 2 days', 'Upper respiratory tract infection',
     'Warm fluids and steam inhalation. No penicillin group antibiotics.',
     NULL, pg_temp.demo_ts(-1, '09:18')),
    ('a0000000-0004-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000003', 'a0000000-0002-4000-8000-000000000003',
     'a0000000-0001-4000-8000-000000000001',
     '{"bp": "124/80", "pulse": 74}',
     'Burning in upper abdomen after meals', 'Acid peptic disease',
     'Avoid spicy food and late dinners.', NULL, pg_temp.demo_ts(-1, '09:47')),
    ('a0000000-0004-4000-8000-000000000004', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000005', 'a0000000-0002-4000-8000-000000000005',
     'a0000000-0001-4000-8000-000000000001',
     '{"bp": "110/70", "pulse": 96, "tempF": 101.4}',
     'Fever and body ache since last night', 'Viral fever',
     'Rest and plenty of fluids. Return if fever lasts beyond 3 days.',
     CURRENT_DATE + 3, pg_temp.demo_ts(0, '09:03')),
    -- Still a draft: this consultation is in progress.
    ('a0000000-0004-4000-8000-000000000005', 'a0000000-0000-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000006', 'a0000000-0002-4000-8000-000000000006',
     'a0000000-0001-4000-8000-000000000001',
     '{"bp": "138/88", "pulse": 80}',
     'Right knee pain for 2 weeks', NULL, NULL, NULL, pg_temp.demo_ts(0, '09:17')),
    ('b0000000-0004-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0003-4000-8000-000000000001', 'b0000000-0002-4000-8000-000000000001',
     'b0000000-0001-4000-8000-000000000001',
     '{"weightKg": 16.2, "tempF": 99.4}',
     'Dry cough for 3 days', 'Acute bronchitis',
     'Keep the child hydrated. Return if breathing becomes fast or noisy.',
     CURRENT_DATE + 4, pg_temp.demo_ts(-1, '10:05')),
    ('b0000000-0004-4000-8000-000000000002', 'b0000000-0000-4000-8000-000000000001',
     'b0000000-0003-4000-8000-000000000002', 'b0000000-0002-4000-8000-000000000002',
     'b0000000-0001-4000-8000-000000000001',
     '{"weightKg": 11.4, "tempF": 98.8}',
     'Loose motions since morning, 4 episodes', 'Acute gastroenteritis',
     'Give ORS after every loose motion. Continue normal feeding.',
     NULL, pg_temp.demo_ts(-1, '10:52'));

INSERT INTO prescription_items (clinic_id, prescription_id, medicine_name, dosage, frequency,
                                duration, instructions, sort_order)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000001',
     'Metformin tablet', '500 mg', '1-0-1', '30 days', 'After food', 0),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000002',
     'Cetirizine tablet', '10 mg', '0-0-1', '5 days', 'At bedtime', 0),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000002',
     'Paracetamol tablet', '500 mg', '1-1-1', '3 days', 'After food, only if fever', 1),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000003',
     'Pantoprazole tablet', '40 mg', '1-0-0', '14 days', 'Half an hour before breakfast', 0),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000004',
     'Paracetamol tablet', '650 mg', '1-1-1', '3 days', 'After food', 0),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000004',
     'ORS sachet', '1 sachet in 1 litre water', 'Sip through the day', '3 days', NULL, 1),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0004-4000-8000-000000000005',
     'Diclofenac gel', 'Thin layer', '1-0-1', '7 days', 'Apply on the knee, do not massage', 0),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0004-4000-8000-000000000001',
     'Paracetamol syrup', '5 ml (120 mg/5 ml)', '1-1-1', '3 days', 'Only if fever', 0),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0004-4000-8000-000000000001',
     'Saline nasal drops', '2 drops each nostril', '1-1-1', '5 days', NULL, 1),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0004-4000-8000-000000000002',
     'ORS sachet', '1 sachet in 1 litre water', 'After every loose motion', '3 days', NULL, 0),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0004-4000-8000-000000000002',
     'Zinc syrup', '5 ml (20 mg/5 ml)', '1-0-0', '14 days', NULL, 1);

UPDATE prescriptions p
SET status = 'FINALIZED',
    finalized_at = a.completed_at
FROM appointments a
WHERE a.id = p.appointment_id
  AND a.status = 'COMPLETED';

-- -----------------------------------------------------------------------------
-- Medicine catalogue
-- -----------------------------------------------------------------------------

INSERT INTO medicine_catalog (clinic_id, name, default_dosage, default_frequency,
                              default_duration, default_instructions, usage_count)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'Paracetamol tablet', '500 mg', '1-1-1', '3 days', 'After food', 2),
    ('a0000000-0000-4000-8000-000000000001', 'Cetirizine tablet', '10 mg', '0-0-1', '5 days', 'At bedtime', 1),
    ('a0000000-0000-4000-8000-000000000001', 'Pantoprazole tablet', '40 mg', '1-0-0', '14 days', 'Half an hour before breakfast', 1),
    ('a0000000-0000-4000-8000-000000000001', 'Metformin tablet', '500 mg', '1-0-1', '30 days', 'After food', 1),
    ('a0000000-0000-4000-8000-000000000001', 'ORS sachet', '1 sachet in 1 litre water', 'Sip through the day', '3 days', NULL, 1),
    ('a0000000-0000-4000-8000-000000000001', 'Diclofenac gel', 'Thin layer', '1-0-1', '7 days', NULL, 1),
    ('b0000000-0000-4000-8000-000000000001', 'Paracetamol syrup', '5 ml (120 mg/5 ml)', '1-1-1', '3 days', 'Only if fever', 1),
    ('b0000000-0000-4000-8000-000000000001', 'Saline nasal drops', '2 drops each nostril', '1-1-1', '5 days', NULL, 1),
    ('b0000000-0000-4000-8000-000000000001', 'ORS sachet', '1 sachet in 1 litre water', 'After every loose motion', '3 days', NULL, 1),
    ('b0000000-0000-4000-8000-000000000001', 'Zinc syrup', '5 ml (20 mg/5 ml)', '1-0-0', '14 days', NULL, 1);

-- -----------------------------------------------------------------------------
-- Payments
-- -----------------------------------------------------------------------------

INSERT INTO payments (clinic_id, appointment_id, patient_id, amount, mode, reference_no, paid_at,
                      received_by, voided_at, voided_by, void_reason)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0003-4000-8000-000000000001',
     'a0000000-0002-4000-8000-000000000001', 500.00, 'UPI', 'DEMO-UPI-0001',
     pg_temp.demo_ts(-1, '09:16'), 'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0003-4000-8000-000000000002',
     'a0000000-0002-4000-8000-000000000002', 500.00, 'CASH', NULL,
     pg_temp.demo_ts(-1, '09:29'), 'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL),
    -- Entered wrongly, voided, then entered again with the right amount.
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0003-4000-8000-000000000003',
     'a0000000-0002-4000-8000-000000000003', 500.00, 'CASH', NULL,
     pg_temp.demo_ts(-1, '09:57'), 'a0000000-0001-4000-8000-000000000003',
     pg_temp.demo_ts(-1, '09:59'), 'a0000000-0001-4000-8000-000000000001',
     'Wrong amount entered; concession fee applies'),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0003-4000-8000-000000000003',
     'a0000000-0002-4000-8000-000000000003', 300.00, 'CASH', NULL,
     pg_temp.demo_ts(-1, '10:00'), 'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0003-4000-8000-000000000005',
     'a0000000-0002-4000-8000-000000000005', 500.00, 'CARD', 'DEMO-CARD-0001',
     pg_temp.demo_ts(0, '09:14'), 'a0000000-0001-4000-8000-000000000003', NULL, NULL, NULL),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0003-4000-8000-000000000001',
     'b0000000-0002-4000-8000-000000000001', 400.00, 'UPI', 'DEMO-UPI-0002',
     pg_temp.demo_ts(-1, '10:20'), 'b0000000-0001-4000-8000-000000000002', NULL, NULL, NULL),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0003-4000-8000-000000000002',
     'b0000000-0002-4000-8000-000000000002', 400.00, 'CASH', NULL,
     pg_temp.demo_ts(-1, '11:06'), 'b0000000-0001-4000-8000-000000000002', NULL, NULL, NULL);

-- -----------------------------------------------------------------------------
-- Notifications. Message ids are placeholders, not ids issued by WhatsApp.
-- Only patients who opted in have notifications.
-- -----------------------------------------------------------------------------

INSERT INTO notifications (clinic_id, patient_id, appointment_id, prescription_id, type,
                           recipient_phone, template_name, template_params, scheduled_at, status,
                           wa_message_id, attempts, last_attempt_at, sent_at, delivered_at,
                           read_at, error_code, error_message)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000001',
     'a0000000-0003-4000-8000-000000000001', NULL, 'APPOINTMENT_REMINDER', '+910000000111',
     'appointment_reminder',
     jsonb_build_array('Ramesh Patil', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE - 1, 'DD Mon YYYY'), '09:00 AM'),
     pg_temp.demo_ts(-2, '18:00'), 'DELIVERED', 'demo-wamid-0001', 1,
     pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:01'),
     NULL, NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000002',
     'a0000000-0003-4000-8000-000000000002', NULL, 'APPOINTMENT_REMINDER', '+910000000111',
     'appointment_reminder',
     jsonb_build_array('Sunita Patil', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE - 1, 'DD Mon YYYY'), '09:15 AM'),
     pg_temp.demo_ts(-2, '18:00'), 'READ', 'demo-wamid-0002', 1,
     pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:01'),
     pg_temp.demo_ts(-2, '19:12'), NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000004',
     'a0000000-0003-4000-8000-000000000004', NULL, 'APPOINTMENT_REMINDER', '+910000000114',
     'appointment_reminder',
     jsonb_build_array('Lata Kamble', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE - 1, 'DD Mon YYYY'), '05:00 PM'),
     pg_temp.demo_ts(-2, '18:00'), 'FAILED', NULL, 3,
     pg_temp.demo_ts(-2, '18:10'), NULL, NULL, NULL,
     '131026', 'Message undeliverable'),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000004',
     'a0000000-0003-4000-8000-000000000010', NULL, 'APPOINTMENT_REMINDER', '+910000000114',
     'appointment_reminder',
     jsonb_build_array('Lata Kamble', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE + 1, 'DD Mon YYYY'), '09:00 AM'),
     pg_temp.demo_ts(0, '18:00'), 'PENDING', NULL, 0, NULL, NULL, NULL, NULL, NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000005',
     'a0000000-0003-4000-8000-000000000011', NULL, 'APPOINTMENT_REMINDER', '+910000000115',
     'appointment_reminder',
     jsonb_build_array('Neha Kulkarni', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE + 1, 'DD Mon YYYY'), '05:00 PM'),
     pg_temp.demo_ts(0, '18:00'), 'PENDING', NULL, 0, NULL, NULL, NULL, NULL, NULL, NULL),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0002-4000-8000-000000000001',
     NULL, 'a0000000-0004-4000-8000-000000000001', 'FOLLOW_UP', '+910000000111',
     'follow_up_reminder',
     jsonb_build_array('Ramesh Patil', 'Sunrise Family Clinic (Demo)',
                       to_char(CURRENT_DATE + 6, 'DD Mon YYYY')),
     pg_temp.demo_ts(5, '10:00'), 'PENDING', NULL, 0, NULL, NULL, NULL, NULL, NULL, NULL),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0002-4000-8000-000000000001',
     'b0000000-0003-4000-8000-000000000001', NULL, 'APPOINTMENT_REMINDER', '+910000000211',
     'appointment_reminder',
     jsonb_build_array('Aarav Hegde', 'Lakeview Child Care Clinic (Demo)',
                       to_char(CURRENT_DATE - 1, 'DD Mon YYYY'), '10:00 AM'),
     pg_temp.demo_ts(-2, '18:00'), 'DELIVERED', 'demo-wamid-0003', 1,
     pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:00'), pg_temp.demo_ts(-2, '18:02'),
     NULL, NULL, NULL),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0002-4000-8000-000000000001',
     'b0000000-0003-4000-8000-000000000005', NULL, 'APPOINTMENT_REMINDER', '+910000000211',
     'appointment_reminder',
     jsonb_build_array('Aarav Hegde', 'Lakeview Child Care Clinic (Demo)',
                       to_char(CURRENT_DATE + 1, 'DD Mon YYYY'), '10:00 AM'),
     pg_temp.demo_ts(0, '18:00'), 'PENDING', NULL, 0, NULL, NULL, NULL, NULL, NULL, NULL),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0002-4000-8000-000000000001',
     NULL, 'b0000000-0004-4000-8000-000000000001', 'FOLLOW_UP', '+910000000211',
     'follow_up_reminder',
     jsonb_build_array('Aarav Hegde', 'Lakeview Child Care Clinic (Demo)',
                       to_char(CURRENT_DATE + 4, 'DD Mon YYYY')),
     pg_temp.demo_ts(3, '10:00'), 'PENDING', NULL, 0, NULL, NULL, NULL, NULL, NULL, NULL);

-- -----------------------------------------------------------------------------
-- Audit log
-- -----------------------------------------------------------------------------

INSERT INTO audit_logs (clinic_id, user_id, action, entity_type, entity_id, old_value, new_value,
                        ip_address, created_at)
VALUES
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000003',
     'PATIENT_CREATED', 'PATIENT', 'a0000000-0002-4000-8000-000000000005',
     NULL, '{"patientCode": "P-000005"}', '192.0.2.10', pg_temp.demo_ts(0, '08:50')),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000001',
     'PRESCRIPTION_FINALIZED', 'PRESCRIPTION', 'a0000000-0004-4000-8000-000000000004',
     '{"status": "DRAFT"}', '{"status": "FINALIZED"}', '192.0.2.11', pg_temp.demo_ts(0, '09:12')),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000001',
     'PAYMENT_VOIDED', 'PAYMENT', NULL,
     '{"amount": 500.00}', '{"voidReason": "Wrong amount entered; concession fee applies"}',
     '192.0.2.11', pg_temp.demo_ts(-1, '09:59')),
    ('a0000000-0000-4000-8000-000000000001', 'a0000000-0001-4000-8000-000000000003',
     'APPOINTMENT_CANCELLED', 'APPOINTMENT', 'a0000000-0003-4000-8000-000000000009',
     '{"status": "BOOKED"}', '{"status": "CANCELLED"}', '192.0.2.10', pg_temp.demo_ts(-1, '18:30')),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0001-4000-8000-000000000002',
     'PATIENT_CREATED', 'PATIENT', 'b0000000-0002-4000-8000-000000000004',
     NULL, '{"patientCode": "P-000004"}', '198.51.100.20', pg_temp.demo_ts(0, '09:45')),
    ('b0000000-0000-4000-8000-000000000001', 'b0000000-0001-4000-8000-000000000001',
     'PRESCRIPTION_FINALIZED', 'PRESCRIPTION', 'b0000000-0004-4000-8000-000000000001',
     '{"status": "DRAFT"}', '{"status": "FINALIZED"}', '198.51.100.21', pg_temp.demo_ts(-1, '10:18'));
