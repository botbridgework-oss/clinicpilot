/**
 * Common generic and brand names, so suggestions work before a clinic has
 * prescribed anything. Names only, with no strengths, doses or contents: those
 * are the doctor's to enter. It is not every product sold in India; other names
 * a doctor uses are added from the clinic's signed prescriptions.
 */
const GENERIC_NAMES = `
Abacavir|Abacavir + Lamivudine|Abiraterone|Acamprosate|Acarbose|Acebrophylline|Aceclofenac|Aceclofenac + Paracetamol
Aceclofenac + Paracetamol + Serratiopeptidase|Aceclofenac + Thiocolchicoside|Acenocoumarol|Acetazolamide
Acetylcysteine|Acitretin|Activated charcoal|Acyclovir|Adapalene|Adefovir|Adenosine|Adrenaline (Epinephrine)
Agomelatine|Albendazole|Albendazole + Ivermectin|Alendronate|Alfacalcidol|Alfuzosin|Aliskiren|Allopurinol|Almotriptan
Alogliptin|Alprazolam|Aluminium hydroxide + Magnesium hydroxide
Aluminium hydroxide + Magnesium hydroxide + Simethicone|Amantadine|Ambrisentan|Ambroxol
Ambroxol + Guaifenesin + Terbutaline|Ambroxol + Levosalbutamol + Guaifenesin|Amikacin|Amiloride|Aminophylline
Amiodarone|Amisulpride|Amitriptyline|Amlodipine|Amlodipine + Atenolol|Amlodipine + Losartan|Amlodipine + Olmesartan
Amlodipine + Valsartan|Amorolfine|Amoxapine|Amoxicillin|Amoxicillin + Clavulanic acid|Amoxicillin + Cloxacillin
Amphotericin B|Ampicillin|Ampicillin + Cloxacillin|Anastrozole|Apixaban|Apremilast|Aprepitant|Aripiprazole
Artemether + Lumefantrine|Artesunate|Ascorbic acid + Zinc|Aspirin|Aspirin + Atorvastatin|Aspirin + Clopidogrel
Atazanavir|Atenolol|Atomoxetine|Atorvastatin|Atorvastatin + Clopidogrel|Atorvastatin + Ezetimibe
Atorvastatin + Fenofibrate|Atropine|Atropine eye drops|Avanafil|Azathioprine|Azelaic acid
Azelastine + Fluticasone nasal spray|Azelastine nasal spray|Azilsartan|Azithromycin|Bacillus clausii|Baclofen
Bambuterol|Beclomethasone|Beclomethasone + Clotrimazole|Bedaquiline|Bempedoic acid|Benfotiamine|Benidipine
Benzathine penicillin|Benzocaine|Benzoyl peroxide|Benzydamine mouthwash|Bepotastine|Betahistine|Betamethasone
Betamethasone + Salicylic acid|Betaxolol|Bethanechol|Bezafibrate|Bicalutamide|Bilastine|Bilastine + Montelukast
Bimatoprost eye drops|Biotin|Bisacodyl|Bismuth subsalicylate|Bisoprolol|Bisoprolol + Hydrochlorothiazide|Blonanserin
Bosentan|Brexpiprazole|Brimonidine|Brinzolamide eye drops|Brivaracetam|Bromfenac eye drops|Bromhexine|Bromocriptine
Budesonide|Budesonide nasal spray|Bumetanide|Buprenorphine|Bupropion|Buspirone|Butenafine|Cabergoline|Caffeine citrate
Calamine lotion|Calcipotriol|Calcitonin|Calcitriol|Calcium acetate|Calcium carbonate + Vitamin D3
Calcium citrate + Vitamin D3|Calcium dobesilate|Calcium gluconate|Calcium polystyrene sulphonate|Canagliflozin
Candesartan|Capecitabine|Capsaicin|Captopril|Carbamazepine|Carbidopa + Levodopa|Carbidopa + Levodopa + Entacapone
Carbimazole|Carbocisteine|Carboprost|Carboxymethylcellulose + Glycerin eye drops|Carboxymethylcellulose eye drops
Cariprazine|Carvedilol|Cefaclor|Cefadroxil|Cefazolin|Cefdinir|Cefditoren|Cefepime|Cefixime|Cefixime + Clavulanic acid
Cefixime + Ofloxacin|Cefoperazone + Sulbactam|Cefotaxime|Cefpodoxime|Cefpodoxime + Clavulanic acid|Cefprozil
Ceftazidime|Ceftriaxone|Ceftriaxone + Sulbactam|Ceftriaxone + Tazobactam|Cefuroxime|Cefuroxime + Clavulanic acid
Celecoxib|Cephalexin|Cetirizine|Chloramphenicol|Chlordiazepoxide|Chlordiazepoxide + Clidinium|Chlorhexidine
Chlorhexidine mouthwash|Chloroquine|Chlorpheniramine|Chlorpheniramine + Dextromethorphan|Chlorpromazine|Chlorthalidone
Chlorzoxazone|Cholecalciferol (Vitamin D3)|Cholestyramine|Ciclesonide|Ciclopirox|Cilnidipine|Cilostazol|Cinacalcet
Cinnarizine|Cinnarizine + Dimenhydrinate|Ciprofloxacin|Ciprofloxacin + Dexamethasone drops|Ciprofloxacin eye drops
Citalopram|Citicoline|Clarithromycin|Clindamycin|Clindamycin + Adapalene|Clindamycin + Benzoyl peroxide
Clindamycin + Clotrimazole|Clobazam|Clobetasol|Clobetasol + Salicylic acid|Clofazimine|Clomiphene|Clomipramine
Clonazepam|Clonidine|Clopidogrel|Clotrimazole|Clotrimazole ear drops|Cloxacillin|Clozapine|Coal tar|Codeine
Coenzyme Q10|Colchicine|Colistin|Conjugated estrogens|Crotamiton|Cyanocobalamin (Vitamin B12)
Cyclobenzaprine|Cyclopentolate eye drops|Cyclophosphamide|Cyclosporine|Cyclosporine eye drops|Cyproheptadine
Cyproterone + Ethinylestradiol|Dabigatran|Daclatasvir|Danazol|Dapagliflozin|Dapagliflozin + Linagliptin
Dapagliflozin + Metformin|Dapagliflozin + Sitagliptin|Dapoxetine|Dapsone|Darifenacin|Darunavir|Deferasirox|Deflazacort
Delamanid|Denosumab|Desloratadine|Desmopressin|Desogestrel + Ethinylestradiol|Desonide|Desvenlafaxine|Dexamethasone
Dexamethasone + Moxifloxacin eye drops|Dexamethasone + Tobramycin eye drops|Dexketoprofen|Dexlansoprazole
Dexrabeprazole|Dextromethorphan|Dextrose|Diacerein|Diazepam|Diclofenac|Diclofenac + Paracetamol
Diclofenac + Paracetamol + Chlorzoxazone|Diclofenac + Serratiopeptidase|Diclofenac + Thiocolchicoside|Diclofenac gel
Dicyclomine|Dicyclomine + Paracetamol|Dienogest|Diethylcarbamazine|Difluprednate eye drops|Digestive enzymes|Digoxin
Diltiazem|Dimenhydrinate|Diosmin + Hesperidin|Diphenhydramine|Diphenoxylate + Atropine|Dipyridamole
Disodium hydrogen citrate|Disulfiram|Divalproex sodium|Docusate sodium|Dolutegravir|Domperidone|Donepezil
Donepezil + Memantine|Dorzolamide + Timolol eye drops|Dorzolamide eye drops|Dosulepin|Doxazosin|Doxepin|Doxofylline
Doxofylline + Montelukast|Doxycycline|Doxylamine + Pyridoxine|Dronedarone|Drospirenone + Ethinylestradiol|Drotaverine
Drotaverine + Mefenamic acid|Dulaglutide|Duloxetine|Dutasteride|Dutasteride + Tamsulosin|Dydrogesterone|Ebastine
Eberconazole|Efavirenz|Efinaconazole|Elagolix|Eletriptan|Empagliflozin|Empagliflozin + Linagliptin
Empagliflozin + Metformin|Emtricitabine + Tenofovir|Enalapril|Enoxaparin|Entacapone|Entecavir|Eperisone|Eplerenone
Eprosartan|Ergotamine + Caffeine|Erlotinib|Ertapenem|Erythromycin|Erythropoietin|Escitalopram
Escitalopram + Clonazepam|Esomeprazole|Esomeprazole + Domperidone|Estradiol|Eszopiclone|Ethamsylate + Tranexamic acid
Ethambutol|Ethamsylate|Ethinylestradiol + Levonorgestrel|Ethionamide|Etizolam|Etodolac|Etophylline + Theophylline
Etoricoxib|Etoricoxib + Paracetamol|Etoricoxib + Thiocolchicoside|Evening primrose oil|Everolimus|Exemestane|Exenatide
Ezetimibe|Famotidine|Faropenem|Favipiravir|Febuxostat|Felodipine|Fenofibrate|Fenofibrate + Rosuvastatin|Fentanyl
Ferric carboxymaltose|Ferrous ascorbate + Folic acid|Ferrous bisglycinate + Folic acid|Ferrous fumarate + Folic acid
Ferrous sulphate|Fesoterodine|Fexofenadine|Fexofenadine + Montelukast|Finasteride|Flavoxate|Flecainide|Fluconazole
Flucytosine|Fludrocortisone|Flunarizine|Flunarizine + Propranolol|Fluocinolone|Fluocinolone + Hydroquinone + Tretinoin
Fluorometholone eye drops|Fluorouracil|Fluoxetine|Flupentixol|Flupentixol + Melitracen|Fluphenazine|Flurbiprofen
Flurbiprofen eye drops|Flutamide|Fluticasone|Fluticasone nasal spray|Fluvastatin|Fluvoxamine|Folic acid|Fondaparinux
Formoterol|Formoterol + Budesonide|Formoterol + Fluticasone|Formoterol + Glycopyrronium|Formoterol + Mometasone
Fosfomycin|Framycetin|Furosemide|Fusidic acid|Fusidic acid + Betamethasone|Fusidic acid + Hydrocortisone|Gabapentin
Gabapentin + Methylcobalamin|Gabapentin + Nortriptyline|Galantamine|Ganciclovir|Gatifloxacin eye drops|Gefitinib
Gemfibrozil|Gemifloxacin|Gentamicin|Glibenclamide|Glibenclamide + Metformin|Gliclazide|Gliclazide + Metformin
Glimepiride|Glimepiride + Metformin|Glimepiride + Metformin + Pioglitazone|Glimepiride + Metformin + Voglibose
Glipizide|Glipizide + Metformin|Glucagon|Glucosamine|Glucosamine + Chondroitin|Glutathione|Glycerin suppository
Glycopyrronium|Goserelin|Granisetron|Griseofulvin|Guaifenesin|Halobetasol|Haloperidol|Heparin|Heparin gel
Hepatitis B vaccine|Human chorionic gonadotropin|Hyaluronic acid|Hydralazine|Hydrochlorothiazide|Hydrocortisone
Hydrogen peroxide|Hydroquinone|Hydroxychloroquine|Hydroxyprogesterone caproate|Hydroxypropyl methylcellulose eye drops
Hydroxyurea|Hydroxyzine|Hyoscine butylbromide|Ibandronate|Ibuprofen|Ibuprofen + Paracetamol|Iguratimod|Imatinib
Imipenem + Cilastatin|Imipramine|Imiquimod|Indapamide|Indomethacin|Inositol|Insulin aspart|Insulin degludec
Insulin detemir|Insulin glargine|Insulin glulisine|Insulin human mixture 30/70|Insulin human regular
Insulin isophane (NPH)|Insulin lispro|Ipratropium|Irbesartan|Irbesartan + Hydrochlorothiazide|Iron polymaltose complex
Iron sucrose|Isabgol (Psyllium husk)|Isoniazid|Isosorbide dinitrate|Isosorbide mononitrate|Isotretinoin|Isoxsuprine
Itopride|Itopride + Pantoprazole|Itraconazole|Ivabradine|Ivermectin|Ketoconazole|Ketoconazole shampoo|Ketoprofen
Ketorolac|Ketorolac eye drops|Ketotifen|Ketotifen eye drops|L-Arginine|L-Methylfolate|Labetalol|Lacidipine|Lacosamide
Lactic acid bacillus|Lactitol|Lactulose|Lafutidine|Lamivudine|Lamivudine + Zidovudine|Lamotrigine|Lansoprazole
Lanthanum carbonate|Latanoprost + Timolol eye drops|Latanoprost eye drops|Leflunomide|Lercanidipine|Letrozole
Leuprolide|Levamisole|Levetiracetam|Levocarnitine|Levocetirizine|Levocetirizine + Montelukast|Levocloperastine
Levodropropizine|Levofloxacin|Levofloxacin + Ornidazole|Levomilnacipran|Levonorgestrel|Levosalbutamol
Levosalbutamol + Beclomethasone|Levosalbutamol + Ipratropium|Levosulpiride|Levosulpiride + Pantoprazole
Levosulpiride + Rabeprazole|Levothyroxine|Lidocaine (Lignocaine)|Lidocaine gel|Linagliptin|Linagliptin + Metformin
Linezolid|Liothyronine|Liquid paraffin|Liquid paraffin + Milk of magnesia|Liraglutide|Lisinopril
Lisinopril + Hydrochlorothiazide|Lithium|Lobeglitazone|Loperamide|Lopinavir + Ritonavir|Loratadine|Lorazepam
Lornoxicam|Lornoxicam + Paracetamol|Losartan|Losartan + Hydrochlorothiazide|Loteprednol eye drops|Loxapine
Lubiprostone|Luliconazole|Lurasidone|Lycopene|Lysine|Macrogol (Polyethylene glycol)|Magaldrate + Simethicone
Magnesium hydroxide|Magnesium sulphate|Magnesium valproate|Mannitol|Mebendazole|Mebeverine
Mebeverine + Chlordiazepoxide|Meclizine|Medroxyprogesterone|Mefenamic acid|Mefenamic acid + Dicyclomine
Mefenamic acid + Tranexamic acid|Mefloquine|Megestrol|Melatonin|Meloxicam|Memantine|Mercaptopurine|Meropenem
Mesalamine|Metaxalone|Metformin|Metformin + Pioglitazone|Metformin + Teneligliptin|Metformin + Voglibose|Methenamine
Methocarbamol|Methotrexate|Methyl salicylate|Methylcobalamin|Methylcobalamin + Alpha lipoic acid|Methyldopa
Methylergometrine|Methylphenidate|Methylprednisolone|Metoclopramide|Metolazone|Metoprolol|Metoprolol + Amlodipine
Metoprolol + Telmisartan|Metronidazole|Mexiletine|Miconazole|Micronised progesterone|Midodrine|Mifepristone
Mifepristone + Misoprostol|Miglitol|Milnacipran|Minocycline|Minoxidil|Mirabegron|Mirabegron + Solifenacin|Mirtazapine
Misoprostol|Mizolastine|Modafinil|Mometasone|Mometasone nasal spray|Montelukast|Morphine|Mosapride|Moxifloxacin
Moxifloxacin eye drops|Moxonidine|Multivitamin|Mupirocin|Mycophenolate mofetil|Myo-inositol|Nadifloxacin|Naltrexone
Nandrolone|Naphazoline eye drops|Naproxen|Naratriptan|Natamycin eye drops|Nateglinide|Nebivolol|Nebivolol + Amlodipine
Nebivolol + Telmisartan|Neomycin + Bacitracin + Polymyxin B|Neostigmine|Nepafenac eye drops|Nevirapine|Niacin
Niacinamide|Nicorandil|Nicotine gum|Nifedipine|Nilutamide|Nimodipine|Nitazoxanide|Nitrazepam|Nitrofurantoin
Nitroglycerin|Norethisterone|Norethisterone + Ethinylestradiol|Norfloxacin|Nortriptyline|Nystatin|Nystatin oral drops
Ofloxacin|Ofloxacin + Metronidazole|Ofloxacin + Ornidazole|Ofloxacin + Tinidazole|Ofloxacin ear drops
Ofloxacin eye drops|Olanzapine|Olanzapine + Fluoxetine|Olmesartan|Olmesartan + Chlorthalidone
Olmesartan + Hydrochlorothiazide|Olopatadine|Olopatadine eye drops|Olopatadine nasal spray|Omega-3 fatty acids
Omeprazole|Omeprazole + Domperidone|Ondansetron|Oral rehydration salts (ORS)|Orlistat|Ormeloxifene|Ornidazole
Orphenadrine|Oseltamivir|Oxaceprol|Oxazepam|Oxcarbazepine|Oxetacaine + Antacid|Oxiconazole|Oxybutynin|Oxymetazoline
Oxymetazoline nasal drops|Oxytocin|Paliperidone|Palonosetron|Pancreatin|Pantoprazole|Pantoprazole + Domperidone
Paracetamol|Paracetamol + Caffeine|Paracetamol + Tramadol|Paracetamol drops|Paracetamol syrup
Paradichlorobenzene ear drops|Paroxetine|Penicillamine|Penicillin V|Pentosan polysulfate|Pentoxifylline|Perampanel
Perindopril|Perindopril + Amlodipine|Perindopril + Indapamide|Permethrin|Pheniramine|Phenobarbitone|Phenylephrine
Phenylephrine eye drops|Phenytoin|Phytomenadione (Vitamin K1)|Pilocarpine eye drops|Pimecrolimus|Pimozide|Pioglitazone
Piperacillin + Tazobactam|Piracetam|Piracetam + Citicoline|Pirfenidone|Piroxicam|Pitavastatin|Podophyllotoxin
Polyvinyl alcohol eye drops|Posaconazole|Potassium chloride|Potassium citrate|Potassium citrate + Citric acid
Potassium magnesium citrate|Povidone iodine|Pramipexole|Prasugrel|Pravastatin|Praziquantel|Prazosin|Prednisolone
Prednisolone eye drops|Pregabalin|Pregabalin + Duloxetine|Pregabalin + Methylcobalamin|Pregabalin + Nortriptyline
Primaquine|Primidone|Probiotic|Procainamide|Prochlorperazine|Procyclidine|Progesterone|Promethazine|Propantheline
Propranolol|Propylthiouracil|Prucalopride|Pseudoephedrine|Pyrantel pamoate|Pyrazinamide|Pyridostigmine
Pyridoxine (Vitamin B6)|Quetiapine|Quinapril|Quinine|Rabeprazole|Rabeprazole + Domperidone|Rabeprazole + Itopride
Rabies vaccine|Racecadotril|Raloxifene|Raltegravir|Ramipril|Ramipril + Amlodipine|Ramipril + Hydrochlorothiazide
Ranolazine|Rasagiline|Rebamipide|Remogliflozin|Repaglinide|Ribavirin|Riboflavin|Rifampicin|Rifampicin + Isoniazid
Rifampicin + Isoniazid + Pyrazinamide|Rifampicin + Isoniazid + Pyrazinamide + Ethambutol|Rifaximin|Rilpivirine
Risedronate|Risperidone|Risperidone + Trihexyphenidyl|Ritonavir|Rivaroxaban|Rivastigmine|Rizatriptan|Roflumilast
Ropinirole|Rosuvastatin|Rosuvastatin + Aspirin|Rosuvastatin + Clopidogrel|Rosuvastatin + Ezetimibe|Roxithromycin
Rufinamide|Rupatadine|Rupatadine + Montelukast|Sacubitril + Valsartan|Safinamide|Salbutamol|Salbutamol + Ambroxol
Salbutamol + Ipratropium|Salicylic acid|Saline nasal drops|Salmeterol|Salmeterol + Fluticasone|Saxagliptin|Secnidazole
Selegiline|Selenium sulphide shampoo|Semaglutide|Senna|Serratiopeptidase|Sertaconazole|Sertraline|Sevelamer|Sildenafil
Silodosin|Silodosin + Dutasteride|Silver sulfadiazine|Silymarin|Simethicone|Simvastatin|Sirolimus|Sitagliptin
Sitagliptin + Dapagliflozin + Metformin|Sitagliptin + Metformin
Sodium alginate + Sodium bicarbonate + Calcium carbonate|Sodium bicarbonate|Sodium chloride eye drops
Sodium cromoglycate eye drops|Sodium fluoride|Sodium hyaluronate eye drops|Sodium picosulfate|Sodium valproate
Sofosbuvir|Sofosbuvir + Velpatasvir|Solifenacin|Sotalol|Spiramycin|Spironolactone|Spironolactone + Furosemide
Spironolactone + Torsemide|Stavudine|Streptokinase|Streptomycin|Sucralfate|Sucralfate + Oxetacaine
Sulfacetamide eye drops|Sulfasalazine|Sulpiride|Sultamicillin|Sumatriptan|Sumatriptan + Naproxen|Sunscreen lotion
Tacrolimus|Tacrolimus ointment|Tadalafil|Tamoxifen|Tamsulosin|Tapentadol|Tazarotene|Telmisartan
Telmisartan + Amlodipine|Telmisartan + Amlodipine + Hydrochlorothiazide|Telmisartan + Chlorthalidone
Telmisartan + Cilnidipine|Telmisartan + Hydrochlorothiazide|Teneligliptin|Tenofovir
Tenofovir + Lamivudine + Dolutegravir|Tenofovir alafenamide|Terazosin|Terbinafine|Terbutaline
Terbutaline + Bromhexine + Guaifenesin|Teriparatide|Testosterone|Tetanus toxoid|Tetrabenazine|Tetracycline|Thalidomide
Theophylline|Thiamine (Vitamin B1)|Thiocolchicoside|Thioridazine|Tianeptine|Tibolone|Ticagrelor|Ticlopidine
Tigecycline|Timolol|Timolol eye drops|Tinidazole|Tiotropium|Tiotropium + Formoterol|Tizanidine|Tobramycin
Tobramycin eye drops|Tofacitinib|Tofisopam|Tolnaftate|Tolperisone|Tolterodine|Tolvaptan|Topiramate|Torsemide|Tramadol
Trandolapril|Tranexamic acid|Travoprost eye drops|Trazodone|Trelagliptin|Tretinoin|Triamcinolone|Triamterene
Trifluoperazine|Trifluoperazine + Trihexyphenidyl|Trihexyphenidyl|Trimetazidine|Trimethoprim
Trimethoprim + Sulfamethoxazole|Trimipramine|Triprolidine|Tropicamide eye drops|Trospium
Trypsin + Bromelain + Rutoside|Trypsin + Chymotrypsin|Typhoid vaccine|Ulipristal|Urea cream|Urofollitropin
Ursodeoxycholic acid|Valacyclovir|Valganciclovir|Valsartan|Valsartan + Hydrochlorothiazide|Vancomycin|Vardenafil
Varenicline|Venlafaxine|Verapamil|Verapamil + Trandolapril|Vericiguat|Vigabatrin|Vilazodone|Vildagliptin
Vildagliptin + Dapagliflozin|Vildagliptin + Metformin|Vitamin A|Vitamin B complex|Vitamin B complex + Vitamin C + Zinc
Vitamin C|Vitamin D3 sachet|Vitamin E|Voglibose|Vonoprazan|Voriconazole|Vortioxetine|Warfarin|White soft paraffin
Xylometazoline nasal drops|Zafirlukast|Zaleplon|Zidovudine|Zinc + Vitamin C|Zinc gluconate syrup|Zinc oxide
Zinc sulphate|Ziprasidone|Zoledronic acid|Zolmitriptan|Zolpidem|Zonisamide|Zopiclone|Zuclopenthixol
`

const BRAND_NAMES = `
Acivir|Aldactone|Allegra|Alprax|Amaryl|Amaryl-M|Amlong|Asthalin|Atarax|Aten|Atorva|Augmentin|Avil|Azee|Azithral
Bactrim|Basalog|Becosules|Becozinc|Betadine|Betaloc|Betnesol|Brilinta|Brufen|Budecort|Buscopan|Calpol|Candid
Candiforce|Canditral|Cardace|Cardivas|Ceftum|Celin|Cepodem|Cetzine|Cialis|Cilacar|Ciplox|Clavam|Clopilet|Combiflam
Concor|Crestor|Crocin|Cyclopam|Defcort|Deriphyllin|Dexona|Diamicron|Disprin|Dolo|Domstal|Doxinate|Doxt-SL|Drotin
Droxyl|Dulcolax|Duolin|Duphalac|Duphaston|Dytor|Ecosprin|Electral|Eliquis|Eltroxin|Emeset|Encorate Chrono
Enterogermina|Envas|Eptoin|Etoshine|Evion|Febrex|Febutaz|Flagyl|Flomist|Fludac|Folvite|Foracort|Forcan|Forxiga|Fucidin
Gabapin|Galvus|Galvus Met|Glucophage|Glycomet|Glycomet-GP|HCQS|Hifenac|Hifenac-P|Hifenac-SP|Humalog|Human Mixtard
Imodium|Ivermectol|Janumet|Januvia|Jardiance|Keppra|Lanoxin|Lantus|Lasix|Letroz|Levipil|Levocet|Levolin|Levomac|Limcee
Lipitor|Lizoforce|Lonazep|Losar|Loxof|Lyrica|Medrol|Meftal|Meftal-Spas|Metolar|Metrogyl|Montair|Montair-LC|Montek-LC
Mox|Moxikind-CV|Naprosyn|Nasivion|Nebicard|Neo-Mercazole|Neosporin|Nexito|Nexium|Nexpro|Niftran|Nizoral|Norvasc
Novamox|NovoRapid|Nucoxia|Oflox|Okacet|Oleanz|Olmezest|Omez|Omnacortil|Ondem|Orofer-XT|Otrivin|Pacimol|Pan|Pan-D
Pantocid|Pantocid-D|Pantop|Pause|Permite|Phenergan|Plavix|Primolut-N|Rablet|Razo|Razo-D|Redotil|Refresh Tears
Regestrone|Restyl|Rivotril|Rosuvas|Septran|Seroflo|Serta|Shelcal|Silverex|Singulair|Siphene|Sorbitrate|Stamlo|Stemetil
Sucrafil|Symbicort|T-Bact|Tamiflu|Taxim-O|Tegretol|Telma|Telma-AM|Telma-H|Tenepride|Tenormin|Tenovate|Thyronorm|Thyrox
Tiova|Trajenta|Ultracet|Urimax|Veltam|Ventolin|Vertin|Viagra|Vigamox|Volix|Voltaren|Vomikind|Voveran|Warf|Wysolone
Xarelto|Xyzal|Zanocin|Zenflox-OZ|Zentel|Zerodol|Zerodol-P|Zerodol-SP|Zifi|Zocon|Zoloft|Zovirax|Zyloric
`

export const COMMON_MEDICINES: string[] = `${GENERIC_NAMES}${BRAND_NAMES}`.split(/[|\n]/).filter((name) => name !== '')
