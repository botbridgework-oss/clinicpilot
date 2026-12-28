/**
 * Common generic names, so suggestions work before a clinic has prescribed
 * anything. Names only, with no strengths or doses: those are the doctor's to
 * enter. Brands a doctor uses are added from the clinic's signed prescriptions.
 */
export const COMMON_MEDICINES: string[] = `
Aceclofenac|Aceclofenac + Paracetamol|Acyclovir|Adapalene|Albendazole|Alendronate|Allopurinol|Alprazolam|Ambroxol
Amikacin|Amiodarone|Amitriptyline|Amlodipine|Amoxicillin|Amoxicillin + Clavulanic acid|Apixaban|Aripiprazole|Aspirin
Atenolol|Atorvastatin|Azathioprine|Azithromycin|Baclofen|Beclomethasone|Benzoyl peroxide|Betahistine|Betamethasone
Bisacodyl|Bisoprolol|Brimonidine|Budesonide|Buspirone|Cabergoline|Calamine lotion|Calcitriol
Calcium carbonate + Vitamin D3|Carbamazepine|Carbimazole|Carboxymethylcellulose eye drops|Carvedilol|Cefadroxil
Cefixime|Cefpodoxime|Ceftriaxone|Cefuroxime|Cephalexin|Cetirizine|Chlorhexidine mouthwash|Chloroquine|Chlorpheniramine
Chlorthalidone|Cholecalciferol (Vitamin D3)|Cilnidipine|Cinnarizine|Ciprofloxacin|Clarithromycin|Clindamycin|Clobetasol
Clonazepam|Clonidine|Clopidogrel|Clotrimazole|Colchicine|Cyproheptadine|Dabigatran|Dapagliflozin|Deflazacort
Desloratadine|Dexamethasone|Dextromethorphan|Diazepam|Diclofenac|Dicyclomine|Digoxin|Diltiazem|Domperidone|Donepezil
Doxycycline|Doxylamine + Pyridoxine|Drotaverine|Duloxetine|Dydrogesterone|Empagliflozin|Enalapril|Erythromycin
Escitalopram|Esomeprazole|Ethamsylate|Etoricoxib|Famotidine|Febuxostat|Fenofibrate|Ferrous ascorbate + Folic acid
Ferrous sulphate|Fexofenadine|Finasteride|Fluconazole|Fluoxetine|Fluticasone|Folic acid|Formoterol + Budesonide
Fosfomycin|Furosemide|Fusidic acid|Gabapentin|Gentamicin|Gliclazide|Glimepiride|Glimepiride + Metformin|Glipizide
Haloperidol|Hydrochlorothiazide|Hydrocortisone|Hydroxychloroquine|Hydroxyzine|Hyoscine butylbromide|Ibuprofen
Ibuprofen + Paracetamol|Indapamide|Insulin aspart|Insulin glargine|Insulin lispro|Ipratropium|Isosorbide mononitrate
Isotretinoin|Itraconazole|Ivermectin|Ketoconazole|Ketorolac|Labetalol|Lactulose|Lamotrigine|Letrozole|Levetiracetam
Levocetirizine|Levocetirizine + Montelukast|Levofloxacin|Levothyroxine|Linagliptin|Linezolid|Lisinopril|Lithium
Loperamide|Loratadine|Lorazepam|Losartan|Losartan + Hydrochlorothiazide|Luliconazole|Mebendazole|Mebeverine
Meclizine|Medroxyprogesterone|Mefenamic acid|Mefenamic acid + Dicyclomine|Melatonin|Mesalamine|Metformin|Methotrexate
Methylcobalamin|Methylprednisolone|Metoclopramide|Metoprolol|Metronidazole|Miconazole|Minoxidil|Mirtazapine|Mometasone
Montelukast|Moxifloxacin|Multivitamin|Mupirocin|Naproxen|Nebivolol|Nicorandil|Nifedipine|Nitrofurantoin|Nitroglycerin
Norethisterone|Norfloxacin|Nystatin|Ofloxacin|Ofloxacin + Ornidazole|Olanzapine|Olmesartan|Olopatadine|Omeprazole
Ondansetron|Oral rehydration salts (ORS)|Oseltamivir|Oxcarbazepine|Oxybutynin|Oxymetazoline nasal drops|Pantoprazole
Pantoprazole + Domperidone|Paracetamol|Paroxetine|Permethrin|Phenytoin|Pioglitazone|Piroxicam|Potassium chloride
Povidone iodine|Pramipexole|Prazosin|Prednisolone|Pregabalin|Probiotic|Prochlorperazine|Progesterone|Promethazine
Propranolol|Quetiapine|Rabeprazole|Rabeprazole + Domperidone|Racecadotril|Ramipril|Rifaximin|Risperidone|Rivaroxaban
Rosuvastatin|Salbutamol|Salicylic acid|Salmeterol + Fluticasone|Saline nasal drops|Secnidazole|Sertraline|Sildenafil
Silver sulfadiazine|Sitagliptin|Sitagliptin + Metformin|Sodium valproate|Solifenacin|Spironolactone|Sucralfate
Sumatriptan|Tadalafil|Tamsulosin|Telmisartan|Telmisartan + Amlodipine|Telmisartan + Hydrochlorothiazide|Teneligliptin
Terbinafine|Theophylline|Thiocolchicoside|Ticagrelor|Timolol eye drops|Tinidazole|Tiotropium|Tizanidine|Tobramycin
Tolterodine|Topiramate|Torsemide|Tramadol|Tranexamic acid|Trimethoprim + Sulfamethoxazole|Trypsin + Chymotrypsin
Ursodeoxycholic acid|Valsartan|Venlafaxine|Verapamil|Vildagliptin|Vildagliptin + Metformin|Vitamin B complex|Vitamin C
Vitamin E|Voglibose|Warfarin|Xylometazoline nasal drops|Zinc sulphate|Zolpidem
`
  .split(/[|\n]/)
  .filter((name) => name !== '')
